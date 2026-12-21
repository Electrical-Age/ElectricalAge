/-
Executable MNA port laws (Lean core only — no Mathlib, compiled into `speccheck`).
Matches the tightened specs for M1 (`getTh`), M2 (`DelayInterSystem2`), M4 (`PowerSource` /
`PowerSourceBipole`), M5 (`BuckConverterProcess`), and M6 (`DroopLaw`).
-/
namespace MnaSpec.PortLaws.Impl

def absF (x : Float) : Float := if x < 0.0 then -x else x
def minF (a b : Float) : Float := if a < b then a else b
def maxF (a b : Float) : Float := if a < b then b else a

/-- Cancellation-free, zero-resistance-safe droop law (M6):
    solves `U * (U - uTh) / rTh = k * (e - U)` i.e. `U^2 + (k * rTh - uTh) * U - k * e * rTh = 0`. -/
def droopTerminalU (uTh rTh e k : Float) (highZ : Bool) : Float :=
  if highZ then e
  else if !rTh.isFinite || !uTh.isFinite || !e.isFinite || !k.isFinite then uTh
  else if rTh <= 0.0 then uTh
  else
    let b := k * rTh - uTh
    let c := -k * e * rTh
    let disc := b * b - 4.0 * c
    if disc < 0.0 then 0.0
    else
      let s := Float.sqrt disc
      if b <= 0.0 then (-b + s) / 2.0
      else if b + s > 0.0 then (-2.0 * c) / (b + s)
      else 0.0

/-- Diode-protected constant-power source terminal voltage (M4):
    floats at `uTh` (zero current) when `p <= 0`, `rTh <= 0`, or `uTh >= uMax`,
    including when `uTh < 0`. Cancellation-free quadratic when `p > 0`. -/
def powerSourceU (uTh rTh p uMax iMax : Float) : Float :=
  if !(uTh.isFinite && rTh.isFinite && p.isFinite) then uTh
  else if p <= 0.0 || rTh <= 0.0 || uTh >= uMax then uTh
  else
    let disc := uTh * uTh + 4.0 * p * rTh
    let s := Float.sqrt disc
    let uQuad :=
      if uTh >= 0.0 then (uTh + s) / 2.0
      else if -uTh + s > 0.0 then (2.0 * p * rTh) / (-uTh + s)
      else 0.0
    let uLim := minF (minF uQuad uMax) (uTh + rTh * iMax)
    if uLim.isNaN || uLim < uTh then uTh else uLim

/-- Bipole constant-power source terminal voltages `(uA, uB)` (M4):
    delegates to `powerSourceU` and floats cleanly when `rTh <= 0` or `uTh >= uMax` or `p <= 0`. -/
def powerSourceBipole (aU aR bU bR p uMax iMax : Float) : Float × Float :=
  let uTh := aU - bU
  let rTh := aR + bR
  let u := powerSourceU uTh rTh p uMax iMax
  if rTh <= 0.0 || !rTh.isFinite then (aU, bU)
  else
    let i := (uTh - u) / rTh
    (aU - i * aR, bU + i * bR)

/-- Cancellation-free `BuckConverterProcess.powerRatio` (M5), clamped to `[1e-4, ∞)`. -/
def buckPowerRatio (aU aR bU bR eta pMax : Float) : Float :=
  let disc := aU * aU - 4.0 * aR * pMax
  let u := if disc > 0.0 then (aU + Float.sqrt disc) / 2.0 else aU / 2.0
  let qa := aR * u
  let qb := -aR * bU
  let qc := eta * bR * (u - aU)
  let d := qb * qb - 4.0 * qa * qc
  if d < 0.0 || qa <= 0.0 then 1e-4
  else
    let s := Float.sqrt d
    let r :=
      if qb <= 0.0 then (-qb + s) / (2.0 * qa)
      else if qb + s > 0.0 then (-2.0 * qc) / (qb + s)
      else 1e-4
    maxF 1e-4 r

/-- Cancellation-free `BuckConverterProcess.limitRatio` (M5), using Vieta's formula
    `rSmall = 2 * qc / (-qb + sqrt(disc))` to avoid subtraction when `|qa * qc| << qb^2`. -/
def buckLimitRatio (aU aR bU bR eta vMax n : Float) : Float :=
  let qa := aR * (vMax - bU)
  let qb := -eta * bR * aU
  let qc := vMax * eta * bR
  if absF qa < 1e-12 * absF qb then minF n (qc / (-qb))
  else
    let disc := qb * qb - 4.0 * qa * qc
    if disc < 0.0 then n * 0.5
    else
      let s := Float.sqrt disc
      let denom := -qb + s
      let rSmall := if denom > 0.0 then (2.0 * qc) / denom else 0.0
      let rBig := if qa > 0.0 then denom / (2.0 * qa) else 0.0
      if rSmall > 0.0 && rSmall < n then rSmall
      else if rBig > 0.0 && rBig < n then rBig
      else n * 0.5

/-- `BuckConverterProcess` operating point `(flowing, uIn, uOut, ratioUsed)` (M5):
    always recomputes `(u, v)` for the final `n` after exiting the limit loop so `v = n * u`
    and output/power caps hold on the last pass too. -/
def buckSolve (aU aR bU bR eta ratio outMax powerMax : Float) : Bool × Float × Float × Float :=
  let outputFloating := !(bR < 1e9)
  let evalUV (n : Float) : Float × Float :=
    let u := (n * aR * bU + eta * bR * aU) / (n * n * aR + eta * bR)
    (u, n * u)
  let (nFinal, u, v) :=
    if aR > 0.0 && bR > 0.0 && aU > 0.0 && (aU + aR + bU + bR).isFinite then
      let rec loop (k : Nat) (n : Float) : Float × Float × Float :=
        let (u, v) := evalUV n
        match k with
        | 0 => (n, u, v)
        | k' + 1 =>
          if v > outMax * (1.0 + 1e-9) then
            let n' := maxF 1e-4 (buckLimitRatio aU aR bU bR eta outMax n)
            loop k' n'
          else if u * (aU - u) / aR > powerMax * (1.0 + 1e-9) then
            let nP := buckPowerRatio aU aR bU bR eta powerMax
            if nP < n then loop k' nP else (n, u, v)
          else (n, u, v)
      loop 6 ratio
    else (ratio, 0.0 / 0.0, 0.0 / 0.0)
  let iIn := if u.isFinite then (aU - u) / aR else 0.0
  let iOut := if v.isFinite then (v - bU) / bR else 0.0
  if !(iIn > 0.0 && iOut > 0.0) || !(u + v).isFinite || outputFloating then
    (false, maxF aU 0.0, maxF bU 0.0, ratio)
  else
    (true, u, v, nFinal)

/-- One-solve Thevenin equivalent from `(uProbe, iProbe, invDiag)` (M1/M2):
    guards `invDiag >= 0` (non-positive / infinite `Rth`) and `Rth >= 1e19` (high impedance). -/
def getThAffine (uProbe iProbe invDiag : Float) : Float × Float :=
  if !invDiag.isFinite || invDiag >= 0.0 then (0.0, 1e19)
  else
    let r := -1.0 / invDiag
    if !r.isFinite || r <= 0.0 || r >= 1e19 then (0.0, 1e19)
    else (uProbe + r * iProbe, r)

/-- `DelayInterSystem2` coupled voltage from two Thevenin ports `(uA, rA)` and `(uB, rB)` (M2):
    when both sides are high-impedance, returns `0.0`; otherwise the resistance-weighted average. -/
def delayCoupleU (uA rA uB rB : Float) : Float :=
  if !(rA.isFinite && rB.isFinite && uA.isFinite && uB.isFinite) || rA <= 0.0 || rB <= 0.0 then 0.0
  else if rA >= 1e19 && rB >= 1e19 then 0.0
  else
    let u := (uA - uB) * rB / (rA + rB) + uB
    if u.isNaN then 0.0 else u

end MnaSpec.PortLaws.Impl
