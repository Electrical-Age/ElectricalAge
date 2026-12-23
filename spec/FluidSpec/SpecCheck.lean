import FluidSpec.Limiter.Impl
import FluidSpec.Step.Impl
import FluidSpec.Flux.Impl
import FluidSpec.Split.Impl
import FluidSpec.AD.Impl
import MnaSpec.PortLaws.Impl
import MnaSpec.Woodbury.Impl
import MnaSpec.SparseLU.Impl
/-
Unified differential checker (`speccheck`, Lean core only — no Mathlib, builds in < 2 s).
Reads tagged hex-encoded vector lines recorded by Java tests (`FLUIDCORE_VECTORS`):
  V ...  Limiter (bit-for-bit 0 ULP, `Skew` in `--control`)
  S ...  Step (`corestep` two-mode books, `steplimit` fraction-to-boundary + chop)
  F ...  Flux (`streams` ±37 cancellation-free, `checksp`, `pumpwork`, `turbinework`, `window`, `flowsig`)
  P ...  Split (`group` MixFluid.split invariants + lam <= 1, `waterair` mv >= 0 + cushion-free vapourMass)
  W ...  WaterGasFast ≡ MixFluid parity (state + slopes)
  M ...  MNA (`droop`, `powersource`, `powerbipole`, `buck`, `getth`, `getth2`, `woodbury`, `symwoodbury`,
         `sparselu`: factors of the matrix within 1e-14, the solves bit for bit)
  A ...  AD (`softplus` ±37, `lift1`, `lift2`, `proj` width-projection nGrad ∈ {0, 2, S+2})

Usage: `lake exe speccheck <vectors-file> [--control] [--suite=V|S|F|P|W|M|A]`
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
  deriving Inhabited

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

-- ===== M: MNA (PortLaws + Woodbury) =====

/-- How far `x` is from solving `a x = b` (`transposed`: `aᵀ x = b`): the largest entry of the residual over the largest of
    `|a| |x| + |b|`. -/
def residual (transposed : Bool) (a : Array (Array Float)) (b x : Array Float) : Float := Id.run do
  let n := b.size
  let mut worst := 0.0
  let mut scale := 0.0
  for i in [:n] do
    let mut r := 0.0 - b[i]!
    let mut s := absF b[i]!
    for j in [:n] do
      let v := (if transposed then a[j]![i]! else a[i]![j]!) * x[j]!
      r := r + v
      s := s + absF v
    if !(absF r ≤ worst) then worst := absF r
    if s > scale then scale := s
  return if scale == 0.0 then worst else worst / scale

/-- Where `L U` is further from `P A Q` than rounding can leave it, by entry: of an entry of row `k`, `m` entries of `L` in
    it, `2^-53 ((2 m + 4) |L| |U| + |A|)`: to first order `m |L| |U|` for the elimination and as much for the product here,
    two roundings each to spare for the pivot, read back as `1 / (1 / pivot)`, and one of `A`'s entry. Not seen: a
    conductance to ground (on the diagonal alone) under that beside a stiff one: 1e-12 S beside about
    `9e3 / (2 m + 5)` S or more, so beside 1 milliohm it may be missed. -/
def luError (a : Array (Array Float)) (f : MnaSpec.SparseLU.Impl.Factors Float) : Option String := Id.run do
  let n := f.rowOf.size
  let sizes (rows : Array (Array (Nat × Float))) := rows.map (·.map fun (j, v) => (j, absF v))
  let lu := MnaSpec.SparseLU.Impl.product f
  let size := MnaSpec.SparseLU.Impl.product { f with l := sizes f.l, u := sizes f.u, invDiag := f.invDiag.map absF }
  for k in [:n] do
    let ops := 2.0 * f.l[k]!.size.toFloat + 4.0
    for j in [:n] do
      let v := a[f.rowOf[k]!]![f.colOf[j]!]!
      if !(absF (lu[k]![j]! - v) ≤ 1.1102230246251565e-16 * (ops * size[k]![j]! + absF v)) then
        return some s!"(L U)[{k},{j}] = {lu[k]![j]!}, A has {v}"
  return none

/-- `sparselu`: Java's own answers solve `A x = b` and `Aᵀ x = b` within rounding (its matrix, its doubles, no factors);
    its factors are well formed, their pivots pass the threshold, `L U` is `P A Q` within rounding, and `solve` and
    `solveTransposed` give Java's doubles from them. `control`: the pivots changed by 1e-6. -/
def checkSparseLU (control : Bool) (t : Array String) : Option String := Id.run do
  let n := t[3]!.toNat!
  let mut at_ := 4
  let mut a : Array (Array Float) := #[]
  for _ in [:n] do
    a := a.push ((Array.range n).map fun c => parseHex t[at_ + c]!)
    at_ := at_ + n
  let rowOf := (Array.range n).map fun k => t[at_ + k]!.toNat!
  let colOf := (Array.range n).map fun k => t[at_ + n + k]!.toNat!
  let skew : Float := if control then 1.0 + 1e-6 else 1.0
  let invDiag := (Array.range n).map fun k => parseHex t[at_ + 2 * n + k]! * skew
  at_ := at_ + 3 * n
  let mut parts : Array (Array (Nat × Float)) := #[]
  for _ in [:2 * n] do
    let m := t[at_]!.toNat!
    parts := parts.push ((Array.range m).map fun i => (t[at_ + 1 + 2 * i]!.toNat!, parseHex t[at_ + 2 + 2 * i]!))
    at_ := at_ + 1 + 2 * m
  let f : MnaSpec.SparseLU.Impl.Factors Float :=
    { rowOf, colOf, invDiag, l := (Array.range n).map fun k => parts[2 * k]!, u := (Array.range n).map fun k => parts[2 * k + 1]! }
  if t.size != at_ + 3 * n then return some s!"{t.size} fields, not {at_ + 3 * n}"
  if !MnaSpec.SparseLU.Impl.wellFormed f then return some "not well formed"
  for k in [:n] do
    for (j, v) in f.u[k]! do
      if 0.1 * absF v * absF invDiag[k]! > 1.0 + 1e-12 then return some s!"pivot {k} is under a tenth of its row's entry {j}"
  if let some e := luError a f then return some e
  if t[2]! == "openswitch" then
    -- a 1e12 ohm switch beside 1 milliohm, its entries of 1e-12 S lost between the two: seen
    if (luError (a.map (·.map fun v => if absF v == 1e-12 then 0.0 else v)) f).isNone then
      return some "a switch of 1e-12 S lost is not noticed"
  let b := (Array.range n).map fun i => parseHex t[at_ + i]!
  let jx := (Array.range n).map fun i => parseHex t[at_ + n + i]!
  let jT := (Array.range n).map fun i => parseHex t[at_ + 2 * n + i]!
  let (r, rT) := (residual false a b jx, residual true a b jT)
  if !(r ≤ 1e-14) then return some s!"A x is {r} from b"
  if !(rT ≤ 1e-14) then return some s!"Aᵀ x is {rT} from b"
  let x := MnaSpec.SparseLU.Impl.solve f b
  let xT := MnaSpec.SparseLU.Impl.solveTransposed f b
  for i in [:n] do
    if !(ulpDist x[i]! jx[i]! == 0) then return some s!"solve x[{i}] spec={x[i]!} java={jx[i]!}"
    if !(ulpDist xT[i]! jT[i]! == 0) then return some s!"solveTransposed x[{i}] spec={xT[i]!} java={jT[i]!}"
  return none

def checkMna (control : Bool) (t : Array String) : String × Option String :=
  let sub := t[1]!
  let src := t[2]!
  let bump := if control then 1e-6 else 0.0
  if sub == "droop" then
    let uTh := parseHex t[3]!
    let rTh := parseHex t[4]!
    let e := parseHex t[5]!
    let k := parseHex t[6]!
    let highZ := t[7]! == "1"
    let jU := parseHex t[8]!
    let specU := MnaSpec.PortLaws.Impl.droopTerminalU uTh rTh e k highZ + bump
    let err :=
      if !jU.isFinite then some s!"non-finite Java droop U={jU} (spec={specU})"
      else if !approxEq specU jU 16 1e-12 1e-12 then some s!"droop U spec={specU} java={jU}"
      else none
    (s!"droop:{src}", err)
  else if sub == "powersource" then
    let uTh := parseHex t[3]!
    let rTh := parseHex t[4]!
    let p := parseHex t[5]!
    let uMax := parseHex t[6]!
    let iMax := parseHex t[7]!
    let jU := parseHex t[8]!
    let specU := MnaSpec.PortLaws.Impl.powerSourceU uTh rTh p uMax iMax + bump
    let err :=
      if !jU.isFinite then some s!"non-finite Java powerSource U={jU} (spec={specU})"
      else if !approxEq specU jU 16 1e-12 1e-12 then some s!"powerSource U spec={specU} java={jU}"
      else none
    (s!"powersource:{src}", err)
  else if sub == "powerbipole" then
    let aU := parseHex t[3]!
    let aR := parseHex t[4]!
    let bU := parseHex t[5]!
    let bR := parseHex t[6]!
    let p := parseHex t[7]!
    let uMax := parseHex t[8]!
    let iMax := parseHex t[9]!
    let jUA := parseHex t[10]!
    let jUB := parseHex t[11]!
    let (sUA, sUB) := MnaSpec.PortLaws.Impl.powerSourceBipole aU aR bU bR p uMax iMax
    let sUA' := sUA + bump
    let err :=
      if !jUA.isFinite || !jUB.isFinite then some s!"non-finite Java powerBipole ({jUA}, {jUB})"
      else if !approxEq sUA' jUA 16 1e-12 1e-12 then some s!"powerBipole uA spec={sUA'} java={jUA}"
      else if !approxEq sUB jUB 16 1e-12 1e-12 then some s!"powerBipole uB spec={sUB} java={jUB}"
      else none
    (s!"powerbipole:{src}", err)
  else if sub == "buck" then
    let aU := parseHex t[3]!
    let aR := parseHex t[4]!
    let bU := parseHex t[5]!
    let bR := parseHex t[6]!
    let eta := parseHex t[7]!
    let ratio := parseHex t[8]!
    let outMax := parseHex t[9]!
    let powerMax := parseHex t[10]!
    let jFlow := t[11]! == "1"
    let jUIn := parseHex t[12]!
    let jUOut := parseHex t[13]!
    let jRatio := parseHex t[14]!
    let (sFlow, sUIn, sUOut, sRatio) :=
      MnaSpec.PortLaws.Impl.buckSolve aU aR bU bR eta ratio outMax powerMax
    let sUOut' := sUOut + bump
    let err :=
      if sFlow != jFlow then some s!"buck flowing spec={sFlow} java={jFlow}"
      else if !approxEq sUIn jUIn 32 1e-9 1e-9 then some s!"buck uIn spec={sUIn} java={jUIn}"
      else if !approxEq sUOut' jUOut 32 1e-9 1e-9 then some s!"buck uOut spec={sUOut'} java={jUOut}"
      else if !approxEq sRatio jRatio 32 1e-9 1e-9 then some s!"buck ratio spec={sRatio} java={jRatio}"
      else none
    (s!"buck:{src}", err)
  else if sub == "getth" then
    let uProbe := parseHex t[3]!
    let iProbe := parseHex t[4]!
    let invDiag := parseHex t[5]!
    let jUTh := parseHex t[6]!
    let jRTh := parseHex t[7]!
    let (sU, sR) := MnaSpec.PortLaws.Impl.getThAffine uProbe iProbe invDiag
    let sU' := sU + bump
    let err :=
      if !approxEq sU' jUTh 16 1e-9 1e-9 then some s!"getTh Uth spec={sU'} java={jUTh}"
      else if !approxEq sR jRTh 16 1e-9 1e-9 then some s!"getTh Rth spec={sR} java={jRTh}"
      else none
    (s!"getth:{src}", err)
  else if sub == "getth2" then
    let sameSub := t[3]! == "1"
    let vA := parseHex t[4]!
    let vB := parseHex t[5]!
    let outA := parseHex t[6]!
    let outB := parseHex t[7]!
    let yAA := parseHex t[8]!
    let yBB := parseHex t[9]!
    let g := parseHex t[10]!
    let stiffA := parseHex t[11]!
    let stiffB := parseHex t[12]!
    let jUA := parseHex t[13]!
    let jRA := parseHex t[14]!
    let jUB := parseHex t[15]!
    let jRB := parseHex t[16]!
    let (sUA, sRA, sUB, sRB) :=
      MnaSpec.PortLaws.Impl.getThTwoPort vA vB outA outB yAA yBB g stiffA stiffB sameSub
    let sUA' := sUA + bump
    let err :=
      if !approxEq sUA' jUA 32 1e-9 1e-9 then some s!"getTh2 uA spec={sUA'} java={jUA}"
      else if !approxEq sRA jRA 32 1e-9 1e-9 then some s!"getTh2 rA spec={sRA} java={jRA}"
      else if !approxEq sUB jUB 32 1e-9 1e-9 then some s!"getTh2 uB spec={sUB} java={jUB}"
      else if !approxEq sRB jRB 32 1e-9 1e-9 then some s!"getTh2 rB spec={sRB} java={jRB}"
      else none
    (s!"getth2:{src}", err)
  else if sub == "sparselu" then
    (s!"sparselu:{src}", checkSparseLU control t)
  else if sub == "woodbury" || sub == "symwoodbury" then
    let sym := sub == "symwoodbury"
    let n := t[3]!.toNat!
    let k := t[4]!.toNat!
    let p := t[5]!.toNat!
    let q := t[6]!.toNat!
    let a0 := (Array.range n).map fun r =>
      (Array.range n).map fun c => parseHex t[7 + r * n + c]!
    let eb := 7 + n * n
    let edges := (Array.range k).map fun j =>
      (parseIdx t[eb + 3 * j]!, parseIdx t[eb + 3 * j + 1]!, parseHex t[eb + 3 * j + 2]!)
    let rb := eb + 3 * k
    let rhs := (Array.range n).map fun i => parseHex t[rb + i]!
    let jX := (Array.range n).map fun i => parseHex t[rb + n + i]!
    let jInvPQ := parseHex t[rb + 2 * n]!
    let (optX, optInv) :=
      if control then
        let a0S : Array (Array Skew) := a0.map (·.map (⟨·⟩))
        let edgesS : Array (Option Nat × Option Nat × Skew) :=
          edges.map fun (oa, ob, d) => (oa, ob, ⟨d⟩)
        let rhsS : Array Skew := rhs.map (⟨·⟩)
        let absS (x : Skew) : Skew := ⟨absF x.v⟩
        let ox := MnaSpec.Woodbury.Impl.woodburySolve absS a0S edgesS rhsS ⟨1e-9⟩
        let oi := MnaSpec.Woodbury.Impl.woodburyInverseAt absS sym a0S edgesS p q ⟨1e-9⟩
        (ox.map (·.map (fun s => s.v + 1e-6)), oi.map (fun s => s.v + 1e-6))
      else
        (MnaSpec.Woodbury.Impl.woodburySolve absF a0 edges rhs 1e-9,
         MnaSpec.Woodbury.Impl.woodburyInverseAt absF sym a0 edges p q 1e-9)
    let err :=
      match optX, optInv with
      | none, _ | _, none => some "singular in Lean woodbury"
      | some sx, some sInv =>
        match (List.range n).firstM fun i =>
          if !approxEq sx[i]! jX[i]! 64 1e-9 1e-9 then
            some s!"x[{i}] spec={sx[i]!} java={jX[i]!}"
          else none
        with
        | some e => some e
        | none =>
          if !approxEq sInv jInvPQ 64 1e-9 1e-9 then
            some s!"inv[{p},{q}] spec={sInv} java={jInvPQ}"
          else none
    (s!"{sub}:{src}", err)
  else
    (s!"unknown:{sub}", some s!"unknown M sub-tag {sub}")

-- ===== A: Forward-mode AD (D.softplus ±37, D.lift functoriality, nGrad width projection) =====

def checkAD (control : Bool) (t : Array String) : String × Option String :=
  let sub := t[1]!
  let src := t[2]!
  let bump := if control then 1e-6 else 0.0
  if sub == "softplus" then
    let xv := parseHex t[3]!
    let xg0 := parseHex t[4]!
    let xg1 := parseHex t[5]!
    let wv := parseHex t[6]!
    let wg0 := parseHex t[7]!
    let wg1 := parseHex t[8]!
    let jV := parseHex t[9]!
    let jG0 := parseHex t[10]!
    let jG1 := parseHex t[11]!
    let r := FluidSpec.AD.Impl.dSoftplus ⟨xv, #[xg0, xg1]⟩ ⟨wv, #[wg0, wg1]⟩
    let v' := r.v + bump
    let err :=
      if !approxEq v' jV 16 0.0 1e-15 then some s!"softplus v spec={v'} java={jV}"
      else if !approxEq r.g[0]! jG0 16 0.0 1e-15 then some s!"softplus g[0] spec={r.g[0]!} java={jG0}"
      else if !approxEq r.g[1]! jG1 16 0.0 1e-15 then some s!"softplus g[1] spec={r.g[1]!} java={jG1}"
      else none
    (s!"softplus:{src}", err)
  else if sub == "lift1" then
    let n := t[3]!.toNat!
    let xv := parseHex t[4]!
    let xg := (Array.range n).map fun i => parseHex t[5 + i]!
    let jb := 5 + n
    let jDirV := parseHex t[jb]!
    let jDirG := (Array.range n).map fun i => parseHex t[jb + 1 + i]!
    let lb := jb + 1 + n
    let jLiftV := parseHex t[lb]!
    let jLiftG := (Array.range n).map fun i => parseHex t[lb + 1 + i]!
    let s := FluidSpec.AD.Impl.dLift1 ⟨xv, xg⟩ FluidSpec.AD.Impl.thermoVLiq
    let sv := s.v + bump
    let err :=
      if !approxEq sv jDirV 32 1e-14 1e-12 then some s!"lift1 dir v spec={sv} java={jDirV}"
      else if !approxEq sv jLiftV 32 1e-14 1e-12 then some s!"lift1 lift v spec={sv} java={jLiftV}"
      else
        (List.range n).firstM fun i =>
          if !approxEq s.g[i]! jDirG[i]! 32 1e-14 1e-12 then
            some s!"lift1 dir g[{i}] spec={s.g[i]!} java={jDirG[i]!}"
          else if !approxEq s.g[i]! jLiftG[i]! 32 1e-14 1e-12 then
            some s!"lift1 lift g[{i}] spec={s.g[i]!} java={jLiftG[i]!}"
          else none
    (s!"lift1:{src}", err)
  else if sub == "lift2" then
    let n := t[3]!.toNat!
    let xv := parseHex t[4]!
    let xg := (Array.range n).map fun i => parseHex t[5 + i]!
    let yb := 5 + n
    let yv := parseHex t[yb]!
    let yg := (Array.range n).map fun i => parseHex t[yb + 1 + i]!
    let jb := yb + 1 + n
    let jDirV := parseHex t[jb]!
    let jDirG := (Array.range n).map fun i => parseHex t[jb + 1 + i]!
    let lb := jb + 1 + n
    let jLiftV := parseHex t[lb]!
    let jLiftG := (Array.range n).map fun i => parseHex t[lb + 1 + i]!
    let s := FluidSpec.AD.Impl.dLift2 ⟨xv, xg⟩ ⟨yv, yg⟩ FluidSpec.AD.Impl.thermoUVap
    let sv := s.v + bump
    let err :=
      if !approxEq sv jDirV 32 1e-11 1e-12 then some s!"lift2 dir v spec={sv} java={jDirV}"
      else if !approxEq sv jLiftV 32 1e-11 1e-12 then some s!"lift2 lift v spec={sv} java={jLiftV}"
      else
        (List.range n).firstM fun i =>
          if !approxEq s.g[i]! jDirG[i]! 32 1e-11 1e-12 then
            some s!"lift2 dir g[{i}] spec={s.g[i]!} java={jDirG[i]!}"
          else if !approxEq s.g[i]! jLiftG[i]! 32 1e-11 1e-12 then
            some s!"lift2 lift g[{i}] spec={s.g[i]!} java={jLiftG[i]!}"
          else none
    (s!"lift2:{src}", err)
  else if sub == "proj" then
    let n := t[3]!.toNat!
    let k := t[4]!.toNat!
    let vFull := parseHex t[5]!
    let gFull := (Array.range n).map fun i => parseHex t[6 + i]!
    let pb := 6 + n
    let vProj := parseHex t[pb]!
    let gProj := (Array.range k).map fun i => parseHex t[pb + 1 + i]!
    let p := FluidSpec.AD.Impl.dProject k ⟨vFull, gFull⟩
    let pv := p.v + bump
    let err :=
      if !approxEq pv vProj 16 1e-12 1e-12 then some s!"proj v full={pv} proj={vProj}"
      else
        (List.range k).firstM fun i =>
          if !approxEq p.g[i]! gProj[i]! 16 1e-12 1e-12 then
            some s!"proj g[{i}] full={p.g[i]!} proj={gProj[i]!}"
          else none
    (s!"proj:{src}", err)
  else
    (s!"unknown:{sub}", some s!"unknown A sub-tag {sub}")

end FluidSpec.SpecCheck

open FluidSpec.SpecCheck in
def main (args : List String) : IO UInt32 := do
  let control := args.contains "--control"
  let suiteArg := args.find? (·.startsWith "--suite=")
  let suiteFilter : Option String := suiteArg.map (fun s => (s.drop 8).toString)
  let files := args.filter (fun a => a != "--control" && !a.startsWith "--suite=")
  let some file := files.head? | do
    IO.eprintln "Usage: speccheck <vectors-file> [--control] [--suite=V|S|F|P|W|M|A]"
    return 2
  let lines := (← IO.FS.lines file).filter (fun l => !l.trimAscii.isEmpty)
  let mut totalV := 0; let mut badV := 0
  let mut totalS := 0; let mut badS := 0
  let mut totalF := 0; let mut badF := 0
  let mut totalP := 0; let mut badP := 0
  let mut totalW := 0; let mut badW := 0
  let mut totalM := 0; let mut badM := 0
  let mut totalA := 0; let mut badA := 0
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
      else if tag == "M" then checkMna control t
      else if tag == "A" then checkAD control t
      else ("?", none)
    match tag with
    | "V" => totalV := totalV + 1; if res.isSome then badV := badV + 1
    | "S" => totalS := totalS + 1; if res.isSome then badS := badS + 1
    | "F" => totalF := totalF + 1; if res.isSome then badF := badF + 1
    | "P" => totalP := totalP + 1; if res.isSome then badP := badP + 1
    | "W" => totalW := totalW + 1; if res.isSome then badW := badW + 1
    | "M" => totalM := totalM + 1; if res.isSome then badM := badM + 1
    | "A" => totalA := totalA + 1; if res.isSome then badA := badA + 1
    | _ => pure ()
    match res with
    | some msg =>
      if printed < 25 then
        IO.println s!"MISMATCH [{tag}] ({src}): {msg}"
        printed := printed + 1
    | none => pure ()
  let total := totalV + totalS + totalF + totalP + totalW + totalM + totalA
  let bad := badV + badS + badF + badP + badW + badM + badA
  IO.println s!"speccheck summary: V={totalV} (bad {badV}), S={totalS} (bad {badS}), F={totalF} (bad {badF}), P={totalP} (bad {badP}), W={totalW} (bad {badW}), M={totalM} (bad {badM}), A={totalA} (bad {badA}); total {total}, mismatches {bad}"
  if total == 0 then
    IO.eprintln "ERROR: 0 vectors checked (vacuous run)"
    return 2
  return if bad == 0 then 0 else 1
