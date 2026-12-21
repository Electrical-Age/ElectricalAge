import FluidSpec.Limiter.Impl
/-
Executable step algorithms (Lean core only, generic in the number type):
- `predictFactor`, `dampedStep`, `alphaOf`, `chopAlpha`, `activePinStep` (`Network.predict`, `stepLimit`, `newton`)
- `adaptive`, `adaptiveGrow` (`Network.adaptive` with `GROW_AFTER`, `hBad`, and budget/OutOfTime early stop)
- `owedAfter`, `coreStepBooks` (`CoreStep.begin` + `CoreStep.finish`, both foreground and background modes)

Used twice: proven over an ordered field in `FluidSpec.Step`, and run bit-for-bit on `Float` against vectors from Java
in `FluidSpec.SpecCheck`.
-/
namespace FluidSpec.Step
open FluidSpec.Limiter

variable {α : Type} [Zero α] [One α] [Add α] [Sub α] [Mul α] [Div α] [LT α] [DecidableLT α]

/-- `Math.min(a, b)` for any ordered type (and `Float`, assuming finite inputs). -/
def min2 (a b : α) : α := if a < b then a else b

/-- `Math.max(a, b)` for any ordered type (and `Float`, assuming finite inputs). -/
def max2 (a b : α) : α := if a < b then b else a

/-- `Math.abs(x)` using only `<` and `0 - x`. -/
def absVal (x : α) : α := if x < 0 then 0 - x else x

/-- Repeated addition of a `Nat` multiple of `x` (avoids needing `OfNat`/`NatCast` in Lean core). -/
def natMul (n : Nat) (x : α) : α :=
  match n with
  | 0 => 0
  | k + 1 => natMul k x + x

/--
Network.predict's factor for a node, from each of its masses and the change the fluxes at the start would make to it:
`if (dm < 0 && m + dm < 0) f = Math.min(f, m > 0 ? 0.9 * m / -dm : 0)`, from 1. (`c`: the 0.9.)
-/
def predictFactor (c : α) (masses : List (α × α)) : α :=
  masses.foldl
    (fun f p => if p.2 < 0 ∧ p.1 + p.2 < 0 then min2 f (if 0 < p.1 then c * p.1 / (0 - p.2) else 0) else f)
    1

/--
Newton's step for a mass it would take below zero: one holding more than the floor limits the whole step (`alphaOf`),
one at or under the floor is stepped on its own instead, `d = -0.99 * Math.max(0, m)`. (`c`: the 0.99.)
-/
def dampedStep (c floor m dm : α) : α :=
  if dm < 0 ∧ m + dm < 0 ∧ ¬ floor < m then 0 - c * pos m else dm

/-- Newton's step length, from each mass's `(floor, m, dm)`: `if (m > floor) alpha = Math.min(alpha, 0.99 * m / -dm)`
for those the step would take below zero, from 1. -/
def alphaOf (c : α) (masses : List (α × α × α)) : α :=
  masses.foldl
    (fun a p => if p.2.2 < 0 ∧ p.2.1 + p.2.2 < 0 ∧ p.1 < p.2.1 then min2 a (c * p.2.1 / (0 - p.2.2)) else a)
    1

/-- Appleyard's pressure chop (`Network.stepLimit`): caps `alpha` so `|change| * alpha <= room` for every `(room, change)` pair. -/
def chopAlpha (alpha0 : α) (chops : List (α × α)) : α :=
  chops.foldl
    (fun a p =>
      let mag := absVal p.2
      if p.1 < mag * a then p.1 / mag else a)
    alpha0

/-- Active-set overshoot pin (`Network.newton`, OVERSHOOT): pins an overdrawn row to `-c * max(0, m)` (`c = 0.99`). -/
def activePinStep (c floor overshoot m dm : α) : α :=
  if dm < 0 ∧ m + dm < 0 ∧ (¬ floor < m ∨ overshoot * m < 0 - dm) then 0 - c * pos m else dm

/--
`Network.adaptive`'s loop, as the time it covers: from `t` with the next length `h`, `ok t h` saying whether the
solve of length `h` from `t` converged. A success moves on and doubles the length; a failure halves it, and ends the
step where it is once the length is under `hMin`. At most `n` solves (`MAX_SUBSTEPS`).
-/
def adaptive (ok : α → α → Bool) (dt hMin : α) : Nat → α → α → α
  | 0, t, _ => t
  | n + 1, t, h =>
    if ¬ t < dt then t
    else
      let step := min2 h (dt - t)
      if ok t step then adaptive ok dt hMin n (t + step) (step + step)
      else if step / (1 + 1) < hMin then t
      else adaptive ok dt hMin n t (step / (1 + 1))

/--
`Network.adaptive` with `GROW_AFTER` (wait `growAfter` consecutive successes before doubling), `hBad` (never grow into
a size that already failed), and `budgetOk` (`OutOfTime` / `CUT_SHORT` early exit).
-/
def adaptiveGrow (ok budgetOk : α → α → Bool) (dt hMin : α) (growAfter : Nat) :
    Nat → α → α → Nat → Option α → α
  | 0, t, _, _, _ => t
  | n + 1, t, h, streak, hBad =>
    if ¬ t < dt then t
    else
      let step := min2 h (dt - t)
      if !budgetOk t step then t
      else if ok t step then
        let t' := t + step
        let streak' := streak + 1
        let wantGrow := decide (growAfter ≤ streak')
        let h2 := step + step
        let h' := if wantGrow then
            match hBad with
            | some b => if h2 < b then h2 else step
            | none => h2
          else step
        let streak'' := if wantGrow then 0 else streak'
        adaptiveGrow ok budgetOk dt hMin growAfter n t' h' streak'' hBad
      else
        let half := step / (1 + 1)
        if half < hMin then t
        else adaptiveGrow ok budgetOk dt hMin growAfter n t half 0 (some step)

/-- Foreground-only time books (`CoreStep` sync path): returns `(asked, owedAfter, dropped)`. -/
def owedAfter (dt owed cap done : α) : α × α × α :=
  let ask := dt + min2 owed dt
  let o := owed - (ask - dt) + pos (ask - done)
  (ask, min2 o cap, pos (o - cap))

/--
Full two-mode time books for `CoreStep.begin` + `CoreStep.finish`:
- Foreground (`bg = false`): adds `(ticks - 1) * dt` to `owed`, clips excess above `cap` into `droppedPre` (not silently!),
  asks `dt + min(owed, dt)` (capped at `2 * dt`, never below `dt` when `0 <= owed`), subtracts `ask - dt` from `owed`,
  credits `doneEff = if sane then done else 0`, adds `max(0, ask - doneEff)` back to `owed`, and clips `owed` to `cap`.
- Background (`bg = true`): asks `span * dt`, leaves `owed` untouched (NEVER subtracts `(span - 1) * dt`!), drops
  `(ticks - span) * dt + max(0, ask - doneEff)` (assuming `span <= ticks`).

Returns `(ask, owedOut, droppedOut)`.
-/
def coreStepBooks (bg : Bool) (dt owed cap : α) (ticks span : Nat) (done : α) (sane : Bool) : α × α × α :=
  let doneEff := if sane then done else 0
  if bg then
    let ask := natMul span dt
    let droppedPre := natMul (ticks - span) dt
    let droppedStep := pos (ask - doneEff)
    (ask, owed, droppedPre + droppedStep)
  else
    let owed1 := owed + natMul (ticks - 1) dt
    let droppedPre := pos (owed1 - cap)
    let owedClamped := min2 owed1 cap
    let ask := dt + min2 owedClamped dt
    let owedAfterBegin := owedClamped - (ask - dt)
    let owed2 := owedAfterBegin + pos (ask - doneEff)
    let owedOut := min2 owed2 cap
    let droppedPost := pos (owed2 - cap)
    (ask, owedOut, droppedPre + droppedPost)

end FluidSpec.Step
