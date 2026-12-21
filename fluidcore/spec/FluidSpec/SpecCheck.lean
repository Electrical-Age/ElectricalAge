import FluidSpec.Limiter.Impl
import FluidSpec.Step.Impl
import FluidSpec.Flux.Impl
import FluidSpec.Split.Impl
/-
Unified differential checker (`speccheck`, Lean core only — no Mathlib, builds in < 2 s).
Reads tagged hex-encoded vector lines recorded by Java tests (`FLUIDCORE_VECTORS`):
  V ...  Limiter (bit-for-bit 0 ULP, `Skew` in `--control`)
  S ...  Step (`corestep` two-mode books, `steplimit` fraction-to-boundary + chop)
  F ...  Flux (`streams` ±37 cancellation-free, `checksp`, `pumpwork`, `turbinework`, `window`, `flowsig`)
  P ...  Split (`group` MixFluid.split invariants + lam <= 1, `waterair` mv >= 0 + cushion-free vapourMass)
  W ...  WaterGasFast ≡ MixFluid parity (state + slopes)

Usage: `lake exe speccheck <vectors-file> [--control] [--suite=V|S|F|P|W]`
Fails if any mismatch is found OR if any requested suite has 0 vectors (non-vacuity).
-/
open FluidSpec.Limiter
open FluidSpec.Step

namespace FluidSpec.SpecCheck

def hexVal (c : Char) : Nat :=
  if '0' ≤ c ∧ c ≤ '9' then c.toNat - '0'.toNat
  else if 'a' ≤ c ∧ c ≤ 'f' then c.toNat - 'a'.toNat + 10
  else c.toNat - 'A'.toNat + 10

def parseHex (s : String) : Float :=
  Float.ofBits (UInt64.ofNat (s.foldl (fun n c => 16 * n + hexVal c) 0))

def parseIdx (s : String) : Option Nat :=
  if s.startsWith "-" then none else some s.toNat!

def absF (x : Float) : Float := if x < 0.0 then -x else x

def maxF (a b : Float) : Float := if a < b then b else a

def ulpDist (a b : Float) : UInt64 :=
  if a.toBits == b.toBits then 0
  else if a == 0.0 && b == 0.0 then 0
  else
    let ba := a.toBits
    let bb := b.toBits
    -- Both same sign bit
    if (ba >>> 63) == (bb >>> 63) then
      if ba > bb then ba - bb else bb - ba
    else
      UInt64.ofNat 1000000000

def approxEq (a b : Float) (maxUlps : UInt64) (absTol relTol : Float) : Bool :=
  if a.isNaN || b.isNaN then false
  else if a.isInf || b.isInf then a.toBits == b.toBits
  else if ulpDist a b ≤ maxUlps then true
  else absF (a - b) ≤ relTol * maxF (absF a) (absF b) + absTol

/-- Doubles that divide via reciprocal multiplication — wrong in the last place (`--control`). -/
structure Skew where
  v : Float

instance : Zero Skew := ⟨⟨0⟩⟩
instance : One Skew := ⟨⟨1⟩⟩
instance : Add Skew := ⟨fun a b => ⟨a.v + b.v⟩⟩
instance : Sub Skew := ⟨fun a b => ⟨a.v - b.v⟩⟩
instance : Mul Skew := ⟨fun a b => ⟨a.v * b.v⟩⟩
instance : Div Skew := ⟨fun a b => ⟨a.v * (1 / b.v)⟩⟩
instance : LT Skew := ⟨fun a b => a.v < b.v⟩
instance : DecidableLT Skew := fun a b => inferInstanceAs (Decidable (a.v < b.v))

-- ===== V: Limiter (exact 0 ULP) =====

def edgesOf (moves : List (Move Float)) : Nat :=
  moves.foldl (fun g mv => match mv.edge with | some e => max g (e + 1) | none => g) 0

def checkLimiter (control : Bool) (t : Array String) : String × Option String :=
  let src := t[1]!
  let C := t[2]!.toNat!
  let M := t[3]!.toNat!
  let down := t[4]!.toNat!
  let up := t[5]!.toNat!
  let slack := parseHex t[6]!
  let jPasses := t[7]!.toNat!
  let n := t[8]!.toNat!
  let y0 := (Array.range M).map fun i => parseHex t[9 + i]!
  let mb := 9 + M
  let moves := (List.range n).map fun j =>
    { src := parseIdx t[mb + 5 * j]!, dst := parseIdx t[mb + 5 * j + 1]!, k := t[mb + 5 * j + 2]!.toNat!,
      amt := parseHex t[mb + 5 * j + 3]!, edge := parseIdx t[mb + 5 * j + 4]! : Move Float }
  let sb := mb + 5 * n
  let jScale := (Array.range M).map fun i => parseHex t[sb + i]!
  let jY := (Array.range M).map fun i => parseHex t[sb + M + i]!
  let (y, scale, passes) :=
    if control then
      let r := apply (α := Skew) C M (edgesOf moves) ⟨slack⟩ down up (fun i => ⟨y0[i]!⟩)
        (moves.map fun mv => { src := mv.src, dst := mv.dst, k := mv.k, amt := ⟨mv.amt⟩, edge := mv.edge })
      (fun i => (r.1 i).v, fun i => (r.2.1 i).v, r.2.2)
    else
      apply C M (edgesOf moves) slack down up (fun i => y0[i]!) moves
  let err :=
    if passes != jPasses then some s!"passes {passes}, Java {jPasses}"
    else
      (List.range M).firstM fun i =>
        if (scale i).toBits != jScale[i]!.toBits then some s!"scale[{i}] {scale i}, Java {jScale[i]!}"
        else if (y i).toBits != jY[i]!.toBits then some s!"y[{i}] {y i}, Java {jY[i]!}"
        else none
  (src, err)

-- ===== S: Step (corestep, steplimit) =====

def checkStep (control : Bool) (t : Array String) : String × Option String :=
  let sub := t[1]!
  let src := t[2]!
  if sub == "corestep" then
    let bg := t[3]! == "1"
    let dt := parseHex t[4]!
    let owed0 := parseHex t[5]!
    let cap := parseHex t[6]!
    let ticks := t[7]!.toNat!
    let span := t[8]!.toNat!
    let done := parseHex t[9]!
    let sane := t[10]! == "1"
    let jAsk := parseHex t[11]!
    let jOwed := parseHex t[12]!
    let jDrop := parseHex t[13]!
    let (ask, owedOut, dropOut) := coreStepBooks (α := Float) bg dt owed0 cap ticks span done sane
    let ask' := if control then ask + 1e-6 else ask
    let err :=
      if !approxEq ask' jAsk 8 1e-12 1e-12 then some s!"ask spec={ask'} java={jAsk}"
      else if !approxEq owedOut jOwed 8 1e-12 1e-12 then some s!"owedOut spec={owedOut} java={jOwed}"
      else if !approxEq dropOut jDrop 8 1e-12 1e-12 then some s!"dropped spec={dropOut} java={jDrop}"
      else none
    (s!"corestep:{src}", err)
  else if sub == "steplimit" then
    let c := parseHex t[3]!
    let nMass := t[4]!.toNat!
    let masses := (List.range nMass).map fun i =>
      (parseHex t[5 + 3 * i]!, (parseHex t[6 + 3 * i]!, parseHex t[7 + 3 * i]!))
    let cb := 5 + 3 * nMass
    let nChop := t[cb]!.toNat!
    let chops := (List.range nChop).map fun i =>
      (parseHex t[cb + 1 + 2 * i]!, parseHex t[cb + 2 + 2 * i]!)
    let jAlpha := parseHex t[cb + 1 + 2 * nChop]!
    let a :=
      if control then
        let mS : List (Skew × Skew × Skew) := masses.map fun (fl, (m, dm)) => (⟨fl⟩, (⟨m⟩, ⟨dm⟩))
        let cS : List (Skew × Skew) := chops.map fun (r, ch) => (⟨r⟩, ⟨ch⟩)
        (chopAlpha (alphaOf (α := Skew) ⟨c⟩ mS) cS).v
      else
        chopAlpha (alphaOf (α := Float) c masses) chops
    let err := if a.toBits != jAlpha.toBits then some s!"alpha spec={a} java={jAlpha}" else none
    (s!"steplimit:{src}", err)
  else
    (s!"unknown:{sub}", some s!"unknown S sub-tag {sub}")

-- ===== F: Flux =====

def checkFlux (control : Bool) (t : Array String) : String × Option String :=
  let sub := t[1]!
  let src := t[2]!
  let bump := if control then 1e-6 else 0.0
  if sub == "streams" then
    let g := parseHex t[3]!
    let S := parseHex t[4]!
    let dp := parseHex t[5]!
    let jQp := parseHex t[6]!
    let jQm := parseHex t[7]!
    let (qp, qm) := Flux.Impl.streams g S dp
    let qp' := qp + bump
    let err :=
      if jQp < 0.0 || jQm < 0.0 then some s!"negative Java stream qp={jQp} qm={jQm}"
      else if !approxEq qp' jQp 16 0.0 1e-14 then some s!"qp spec={qp'} java={jQp} (x={dp / S})"
      else if !approxEq qm jQm 16 0.0 1e-14 then some s!"qm spec={qm} java={jQm} (x={dp / S})"
      else none
    (s!"streams:{src}", err)
  else if sub == "checksp" then
    let x := parseHex t[3]!
    let jVal := parseHex t[4]!
    let v := Flux.Impl.checkSp x + bump
    let err :=
      if x <= 0.0 && jVal != 0.0 then some s!"non-zero checkSp at x={x}: java={jVal}"
      else if !approxEq v jVal 16 0.0 1e-14 then some s!"checkSp({x}) spec={v} java={jVal}"
      else none
    (s!"checksp:{src}", err)
  else if sub == "pumpwork" then
    let qMass := parseHex t[3]!
    let rhoFluid := parseHex t[4]!
    let eta := parseHex t[5]!
    let S := parseHex t[6]!
    let drive := parseHex t[7]!
    let jW := parseHex t[8]!
    let w := Flux.Impl.pumpWork qMass rhoFluid eta S drive + bump
    let err :=
      if !approxEq w jW 16 1e-12 1e-12 then some s!"pumpWork spec={w} java={jW}"
      else none
    (s!"pumpwork:{src}", err)
  else if sub == "turbinework" then
    let eta := parseHex t[3]!
    let drop := parseHex t[4]!
    let q := parseHex t[5]!
    let xw := parseHex t[6]!
    let jW := parseHex t[7]!
    let w := Flux.Impl.turbineWork eta drop q xw + bump
    let err :=
      if !approxEq w jW 16 1e-12 1e-12 then some s!"turbineWork spec={w} java={jW}"
      else none
    (s!"turbinework:{src}", err)
  else if sub == "window" then
    let B := parseHex t[3]!
    let f := parseHex t[4]!
    let top := parseHex t[5]!
    let jW := parseHex t[6]!
    let w := Flux.Impl.window B f top + bump
    let err :=
      if !approxEq w jW 8 0.0 1e-14 then some s!"window({B},{f},{top}) spec={w} java={jW}"
      else none
    (s!"window:{src}", err)
  else if sub == "flowsig" then
    let x := parseHex t[3]!
    let jV := parseHex t[4]!
    let v := Flux.Impl.flowSigma x + bump
    let err :=
      if !approxEq v jV 8 0.0 1e-14 then some s!"flowSigma({x}) spec={v} java={jV}"
      else none
    (s!"flowsig:{src}", err)
  else
    (s!"unknown:{sub}", some s!"unknown F sub-tag {sub}")

-- ===== P: Split =====

def checkSplit (control : Bool) (t : Array String) : String × Option String :=
  let sub := t[1]!
  let src := t[2]!
  if sub == "group" then
    let k := t[3]!.toNat!
    let n := (Array.range k).map fun i => parseHex t[4 + i]!
    let c := (Array.range k).map fun i => parseHex t[4 + k + i]!
    let x := (Array.range k).map fun i => parseHex t[4 + 2 * k + i]!
    let ml := (Array.range k).map fun i => parseHex t[4 + 3 * k + i]!
    let mv := (Array.range k).map fun i => parseHex t[4 + 4 * k + i]!
    let N := parseHex t[4 + 5 * k]!
    let lam := parseHex t[5 + 5 * k]!
    let lam' := if control then lam + 0.5 else lam
    (s!"group:{src}", Split.Impl.checkGroupSplit n c x ml mv N lam' 1e-9)
  else if sub == "waterair" then
    let mw := parseHex t[3]!
    let ma := parseHex t[4]!
    let V := parseHex t[5]!
    let ml := parseHex t[6]!
    let mv := parseHex t[7]!
    let pv := parseHex t[8]!
    let vapAir := parseHex t[9]!
    let mv' := if control then mv - 1.0 else mv
    (s!"waterair:{src}", Split.Impl.checkWaterAirSplit mw ma V ml mv' pv vapAir 1e-12)
  else
    (s!"unknown:{sub}", some s!"unknown P sub-tag {sub}")

-- ===== W: WaterGasFast ≡ MixFluid parity =====

def checkParity (control : Bool) (t : Array String) : String × Option String :=
  let src := t[1]!
  let k := t[2]!.toNat!
  let fast := (Array.range k).map fun i => parseHex t[3 + i]!
  let mix := (Array.range k).map fun i => parseHex t[3 + k + i]!
  let fast' := if control && fast.size > 0 then fast.set! 0 (fast[0]! + 1.0) else fast
  (s!"parity:{src}", Split.Impl.checkFastParity fast' mix 1e-8 1e-12)

end FluidSpec.SpecCheck

open FluidSpec.SpecCheck in
def main (args : List String) : IO UInt32 := do
  let control := args.contains "--control"
  let suiteArg := args.find? (·.startsWith "--suite=")
  let suiteFilter : Option String := suiteArg.map (fun s => (s.drop 8).toString)
  let files := args.filter (fun a => a != "--control" && !a.startsWith "--suite=")
  let some file := files.head? | do
    IO.eprintln "Usage: speccheck <vectors-file> [--control] [--suite=V|S|F|P|W]"
    return 2
  let lines := (← IO.FS.lines file).filter (fun l => !l.trimAscii.isEmpty)
  let mut totalV := 0; let mut badV := 0
  let mut totalS := 0; let mut badS := 0
  let mut totalF := 0; let mut badF := 0
  let mut totalP := 0; let mut badP := 0
  let mut totalW := 0; let mut badW := 0
  let mut printed := 0
  let want (tag : String) : Bool :=
    match suiteFilter with
    | none => true
    | some f => f == tag
  for line in lines do
    let t := (line.splitOn " ").toArray
    if t.size < 2 then continue
    let tag := t[0]!
    if !want tag then continue
    let (src, res) :=
      if tag == "V" then checkLimiter control t
      else if tag == "S" then checkStep control t
      else if tag == "F" then checkFlux control t
      else if tag == "P" then checkSplit control t
      else if tag == "W" then checkParity control t
      else ("?", none)
    match tag with
    | "V" => totalV := totalV + 1; if res.isSome then badV := badV + 1
    | "S" => totalS := totalS + 1; if res.isSome then badS := badS + 1
    | "F" => totalF := totalF + 1; if res.isSome then badF := badF + 1
    | "P" => totalP := totalP + 1; if res.isSome then badP := badP + 1
    | "W" => totalW := totalW + 1; if res.isSome then badW := badW + 1
    | _ => pure ()
    match res with
    | some msg =>
      if printed < 25 then
        IO.println s!"MISMATCH [{tag}] ({src}): {msg}"
        printed := printed + 1
    | none => pure ()
  let total := totalV + totalS + totalF + totalP + totalW
  let bad := badV + badS + badF + badP + badW
  IO.println s!"speccheck summary: V={totalV} (bad {badV}), S={totalS} (bad {badS}), F={totalF} (bad {badF}), P={totalP} (bad {badP}), W={totalW} (bad {badW}); total {total}, mismatches {bad}"
  if total == 0 then
    IO.eprintln "ERROR: 0 vectors checked (vacuous run)"
    return 2
  return if bad == 0 then 0 else 1
