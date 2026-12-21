import Mathlib
import FluidSpec.Limiter.Proofs
import FluidSpec.Step.Impl
/-
A whole step. Network.step ends in one or more calls of Limiter.apply, each from where the last ended (the whole
step; or halves, quarters, ... when Newton did not converge; a call whose result is discarded is undone exactly). So
what holds of each call holds of the step. Before each call, Newton tries states; the rules that keep their masses
from going below zero are here too, alongside adaptive sub-stepping and CoreStep's two-mode time books.

All executable algorithms live in `FluidSpec.Step.Impl` (Lean core only) and are both proven here over any ordered
field and checked on `Float` against Java in `FluidSpec.SpecCheck`.
-/
namespace FluidSpec.Step
open FluidSpec.Limiter Finset

set_option linter.unusedSectionVars false

variable {α : Type} [Field α] [LinearOrder α] [IsStrictOrderedRing α]

private theorem ifPos {c : Prop} [Decidable c] {β : Type} {a b : β} (h : c) : (if c then a else b) = a := by
  simp only [h, ↓reduceIte]

private theorem ifNeg {c : Prop} [Decidable c] {β : Type} {a b : β} (h : ¬c) : (if c then a else b) = b := by
  simp only [h, ↓reduceIte]

private theorem min2_eq_min (a b : α) : min2 a b = min a b := by
  unfold min2
  rcases lt_or_ge a b with h | h
  · rw [ifPos h, min_eq_left h.le]
  · rw [ifNeg (not_lt.mpr h), min_eq_right h]

private theorem max2_eq_max (a b : α) : max2 a b = max a b := by
  unfold max2
  rcases lt_or_ge a b with h | h
  · rw [ifPos h, max_eq_right h.le]
  · rw [ifNeg (not_lt.mpr h), max_eq_left h]

private theorem absVal_eq_abs (x : α) : absVal x = |x| := by
  unfold absVal
  rcases lt_or_ge x 0 with h | h
  · rw [ifPos h, zero_sub, abs_of_neg h]
  · rw [ifNeg (not_lt.mpr h), abs_of_nonneg h]

private theorem natMul_eq_mul (n : Nat) (x : α) : natMul n x = (n : α) * x := by
  induction n with
  | zero => simp [natMul]
  | succ k ih =>
    simp only [natMul, ih, Nat.cast_succ]
    ring

/-! ### The calls of a step -/

/-- The cells after a step's calls of `apply`, each with its own moves, in order. -/
def run (C M : Nat) (slack : α) (down up : Nat) (calls : List (List (Move α))) (y0 : Nat → α) : Nat → α :=
  calls.foldl (fun y moves => (apply C M 0 slack down up y moves).1) y0

/-- (Java's count of edges only sizes two arrays.) -/
theorem apply_edges (C M G G' : Nat) (slack : α) (down up : Nat) (y0 : Nat → α) (moves : List (Move α)) :
    apply C M G slack down up y0 moves = apply C M G' slack down up y0 moves := by
  rw [apply_eq, apply_eq]

/-- **A step conserves.** If every move of every call has both ends in a set of cells or neither, the set's total is
the same after the step. -/
theorem run_conserves (C M : Nat) (slack : α) (down up : Nat) (K : Finset Nat) (calls : List (List (Move α)))
    (h : ∀ moves ∈ calls, ∀ mv ∈ moves, within K (srcCell C mv) ↔ within K (dstCell C mv)) (y0 : Nat → α) :
    ∑ i ∈ K, run C M slack down up calls y0 i = ∑ i ∈ K, y0 i := by
  unfold run
  induction calls generalizing y0 with
  | nil => rfl
  | cons moves rest ih =>
    rw [List.foldl_cons, ih (fun m hm => h m (List.mem_cons_of_mem _ hm))]
    exact apply_conserves C M 0 slack down up y0 moves K (h moves List.mem_cons_self)

/-- **A step keeps masses positive (exact arithmetic).** Without slack, a mass that starts a step at 0 or more ends
it at 0 or more, however many calls the step took and whatever Newton reached in each. -/
theorem run_mass_nonneg {C M : Nat} (down up : Nat) (calls : List (List (Move α)))
    (hv : ∀ moves ∈ calls, Valid C M moves) {i : Nat} (hi : isMass C i = true) (y0 : Nat → α) (h0 : 0 ≤ y0 i) :
    0 ≤ run C M 1 down up calls y0 i := by
  unfold run
  induction calls generalizing y0 with
  | nil => exact h0
  | cons moves rest ih =>
    rw [List.foldl_cons]
    exact ih (fun m hm => hv m (List.mem_cons_of_mem _ hm)) _
      (apply_mass_nonneg (hv moves List.mem_cons_self) 0 down up y0 hi h0)

/-- `B` is at least what cell `i` had available in each of the calls. -/
def Available (C M : Nat) (slack : α) (down up : Nat) (i : Nat) (B : α) : List (List (Move α)) → (Nat → α) → Prop
  | [], _ => True
  | moves :: rest, y =>
    have_ C y moves (apply C M 0 slack down up y moves).2.1 i ≤ B
      ∧ Available C M slack down up i B rest (apply C M 0 slack down up y moves).1

/--
**A step keeps masses positive (with slack).** A mass ends the step no lower than it started, or no lower than
-(slack - 1) times the most the cell had available in any one call, whichever is lower: the shortfalls of the calls
do not add up.
-/
theorem run_mass_bound {C M : Nat} {slack : α} (hs : 1 ≤ slack) (down up : Nat) {i : Nat} (hi : isMass C i = true)
    (B : α) (calls : List (List (Move α))) (hv : ∀ moves ∈ calls, Valid C M moves) (y0 : Nat → α)
    (hB : Available C M slack down up i B calls y0) :
    min (y0 i) (-((slack - 1) * B)) ≤ run C M slack down up calls y0 i := by
  unfold run
  induction calls generalizing y0 with
  | nil => exact min_le_left _ _
  | cons moves rest ih =>
    rw [List.foldl_cons]
    obtain ⟨hB1, hB2⟩ := hB
    refine le_trans ?_ (ih (fun m hm => hv m (List.mem_cons_of_mem _ hm)) _ hB2)
    have h1 := apply_mass_bound (hv moves List.mem_cons_self) hs 0 down up y0 hi
    have h2 : -((slack - 1) * B)
        ≤ -((slack - 1) * have_ C y0 moves (apply C M 0 slack down up y0 moves).2.1 i) := by
      have : 0 ≤ slack - 1 := sub_nonneg.mpr hs
      nlinarith
    exact le_min (le_trans (le_min (min_le_left _ _) ((min_le_right _ _).trans h2)) h1) (min_le_right _ _)

/-! ### The states Newton tries -/

theorem predictFactor_spec {c : α} (hc : 0 ≤ c) (masses : List (α × α)) :
    0 ≤ predictFactor c masses ∧ predictFactor c masses ≤ 1
      ∧ ∀ p ∈ masses, p.2 < 0 → p.1 + p.2 < 0 →
        predictFactor c masses ≤ if 0 < p.1 then c * p.1 / -p.2 else 0 := by
  unfold predictFactor
  suffices h : ∀ a : α, 0 ≤ a →
      0 ≤ masses.foldl (fun f p => if p.2 < 0 ∧ p.1 + p.2 < 0
          then min2 f (if 0 < p.1 then c * p.1 / (0 - p.2) else 0) else f) a
      ∧ masses.foldl (fun f p => if p.2 < 0 ∧ p.1 + p.2 < 0
          then min2 f (if 0 < p.1 then c * p.1 / (0 - p.2) else 0) else f) a ≤ a
      ∧ ∀ p ∈ masses, p.2 < 0 → p.1 + p.2 < 0 →
        masses.foldl (fun f p => if p.2 < 0 ∧ p.1 + p.2 < 0
          then min2 f (if 0 < p.1 then c * p.1 / (0 - p.2) else 0) else f) a
          ≤ if 0 < p.1 then c * p.1 / -p.2 else 0 from h 1 zero_le_one
  induction masses with
  | nil => intro a ha; exact ⟨ha, le_rfl, fun p hp => absurd hp List.not_mem_nil⟩
  | cons q rest ih =>
    intro a ha
    rw [List.foldl_cons]
    have hterm : q.2 < 0 → 0 ≤ (if 0 < q.1 then c * q.1 / (0 - q.2) else 0) := by
      intro hq
      split_ifs with hm
      · rw [zero_sub]; exact div_nonneg (mul_nonneg hc hm.le) (neg_nonneg.mpr hq.le)
      · exact le_rfl
    by_cases hq : q.2 < 0 ∧ q.1 + q.2 < 0
    · rw [ifPos hq, min2_eq_min]
      obtain ⟨h1, h2, h3⟩ := ih (min a (if 0 < q.1 then c * q.1 / (0 - q.2) else 0)) (le_min ha (hterm hq.1))
      refine ⟨h1, h2.trans (min_le_left _ _), ?_⟩
      intro p hp hp1 hp2
      rcases List.mem_cons.mp hp with rfl | hp
      · simpa only [zero_sub] using h2.trans (min_le_right _ _)
      · exact h3 p hp hp1 hp2
    · rw [ifNeg hq]
      obtain ⟨h1, h2, h3⟩ := ih a ha
      refine ⟨h1, h2, ?_⟩
      intro p hp hp1 hp2
      rcases List.mem_cons.mp hp with rfl | hp
      · exact absurd ⟨hp1, hp2⟩ hq
      · exact h3 p hp hp1 hp2

/-- **The predicted state** (Newton's starting point) has no mass lower than at the start of the step, or than 0. -/
theorem predict_mass {c : α} (hc0 : 0 ≤ c) (hc1 : c ≤ 1) (masses : List (α × α)) {m dm : α}
    (hp : (m, dm) ∈ masses) : min m 0 ≤ m + predictFactor c masses * dm := by
  obtain ⟨hf0, hf1, hf⟩ := predictFactor_spec hc0 masses
  by_cases hdm : dm < 0
  · by_cases hlow : m + dm < 0
    · have h := hf (m, dm) hp hdm hlow
      dsimp only at h
      by_cases hm : 0 < m
      · rw [ifPos hm] at h
        have h2 : predictFactor c masses * -dm ≤ c * m := by
          have := mul_le_mul_of_nonneg_right h (neg_nonneg.mpr hdm.le)
          rwa [div_mul_cancel₀ _ (neg_pos.mpr hdm).ne'] at this
        apply (min_le_right _ _).trans
        nlinarith
      · rw [ifNeg hm] at h
        have hz : predictFactor c masses = 0 := le_antisymm h hf0
        rw [hz, zero_mul, add_zero]
        exact min_le_left _ _
    · apply (min_le_right _ _).trans
      nlinarith [not_lt.mp hlow]
  · apply (min_le_left _ _).trans
    nlinarith [not_lt.mp hdm]

theorem alphaOf_spec (c : α) (masses : List (α × α × α)) :
    alphaOf c masses ≤ 1 ∧ ∀ p ∈ masses, p.2.2 < 0 → p.2.1 + p.2.2 < 0 → p.1 < p.2.1 →
      alphaOf c masses ≤ c * p.2.1 / -p.2.2 := by
  unfold alphaOf
  suffices h : ∀ a : α,
      masses.foldl (fun a p => if p.2.2 < 0 ∧ p.2.1 + p.2.2 < 0 ∧ p.1 < p.2.1
          then min2 a (c * p.2.1 / (0 - p.2.2)) else a) a ≤ a
      ∧ ∀ p ∈ masses, p.2.2 < 0 → p.2.1 + p.2.2 < 0 → p.1 < p.2.1 →
        masses.foldl (fun a p => if p.2.2 < 0 ∧ p.2.1 + p.2.2 < 0 ∧ p.1 < p.2.1
          then min2 a (c * p.2.1 / (0 - p.2.2)) else a) a ≤ c * p.2.1 / -p.2.2 from h 1
  induction masses with
  | nil => intro a; exact ⟨le_rfl, fun p hp => absurd hp List.not_mem_nil⟩
  | cons q rest ih =>
    intro a
    rw [List.foldl_cons]
    by_cases hq : q.2.2 < 0 ∧ q.2.1 + q.2.2 < 0 ∧ q.1 < q.2.1
    · rw [ifPos hq, min2_eq_min]
      obtain ⟨h2, h3⟩ := ih (min a (c * q.2.1 / (0 - q.2.2)))
      refine ⟨h2.trans (min_le_left _ _), ?_⟩
      intro p hp hp1 hp2 hp3
      rcases List.mem_cons.mp hp with rfl | hp
      · simpa only [zero_sub] using h2.trans (min_le_right _ _)
      · exact h3 p hp hp1 hp2 hp3
    · rw [ifNeg hq]
      obtain ⟨h2, h3⟩ := ih a
      refine ⟨h2, ?_⟩
      intro p hp hp1 hp2 hp3
      rcases List.mem_cons.mp hp with rfl | hp
      · exact absurd ⟨hp1, hp2, hp3⟩ hq
      · exact h3 p hp hp1 hp2 hp3

/-- **Newton's step length is strictly positive** whenever `c > 0` and every floor is non-negative. -/
theorem alphaOf_pos {c : α} (hc : 0 < c) (masses : List (α × α × α))
    (hfl : ∀ p ∈ masses, 0 ≤ p.1) : 0 < alphaOf c masses := by
  unfold alphaOf
  suffices h : ∀ a : α, 0 < a →
      0 < masses.foldl (fun a p => if p.2.2 < 0 ∧ p.2.1 + p.2.2 < 0 ∧ p.1 < p.2.1
          then min2 a (c * p.2.1 / (0 - p.2.2)) else a) a from h 1 zero_lt_one
  induction masses with
  | nil => intro a ha; exact ha
  | cons q rest ih =>
    intro a ha
    rw [List.foldl_cons]
    have hfl_q : 0 ≤ q.1 := hfl q List.mem_cons_self
    have hfl_rest : ∀ p ∈ rest, 0 ≤ p.1 := fun p hp => hfl p (List.mem_cons_of_mem _ hp)
    by_cases hq : q.2.2 < 0 ∧ q.2.1 + q.2.2 < 0 ∧ q.1 < q.2.1
    · rw [ifPos hq, min2_eq_min]
      apply ih hfl_rest
      refine lt_min ha ?_
      rw [zero_sub]
      exact div_pos (mul_pos hc (lt_of_le_of_lt hfl_q hq.2.2)) (neg_pos.mpr hq.1)
    · rw [ifNeg hq]
      exact ih hfl_rest a ha

/-- Appleyard's pressure chop preserves positivity and never enlarges `alpha`. -/
theorem chopAlpha_bounds {alpha0 : α} (ha0 : 0 < alpha0) (chops : List (α × α))
    (hroom : ∀ p ∈ chops, 0 < p.1) :
    0 < chopAlpha alpha0 chops ∧ chopAlpha alpha0 chops ≤ alpha0 := by
  unfold chopAlpha
  induction chops generalizing alpha0 with
  | nil => exact ⟨ha0, le_rfl⟩
  | cons q rest ih =>
    rw [List.foldl_cons]
    have hq : 0 < q.1 := hroom q List.mem_cons_self
    have hrest : ∀ p ∈ rest, 0 < p.1 := fun p hp => hroom p (List.mem_cons_of_mem _ hp)
    by_cases h : q.1 < absVal q.2 * alpha0
    · rw [ifPos h]
      have hmag : 0 < absVal q.2 := by
        rw [absVal_eq_abs] at h ⊢
        by_contra hle
        have hz : |q.2| = 0 := le_antisymm (not_lt.mp hle) (abs_nonneg _)
        rw [hz, zero_mul] at h
        linarith
      have hdiv_pos : 0 < q.1 / absVal q.2 := div_pos hq hmag
      have hdiv_le : q.1 / absVal q.2 ≤ alpha0 := (div_le_iff₀ hmag).mpr (by linarith)
      obtain ⟨h1, h2⟩ := ih hdiv_pos hrest
      exact ⟨h1, h2.trans hdiv_le⟩
    · rw [ifNeg h]
      exact ih ha0 hrest

/--
**Every state Newton tries** (the step at any length from 0 to `alphaOf`: the line search halves it) has no mass lower
than the state it steps from, or than 0. With `predict_mass`: no state of a step has a mass lower than the step's
start, or than 0.
-/
theorem trial_mass {c : α} (hc0 : 0 ≤ c) (hc1 : c ≤ 1) (masses : List (α × α × α)) {floor m dm : α}
    (hp : (floor, m, dm) ∈ masses) (hfl : 0 ≤ floor) {t : α} (ht0 : 0 ≤ t) (ht : t ≤ alphaOf c masses) :
    min m 0 ≤ m + t * dampedStep c floor m dm := by
  obtain ⟨ha1, ha⟩ := alphaOf_spec c masses
  have ht1 : t ≤ 1 := ht.trans ha1
  unfold dampedStep
  by_cases hdm : dm < 0
  · by_cases hlow : m + dm < 0
    · by_cases hm : floor < m
      · have h := ht.trans (ha (floor, m, dm) hp hdm hlow hm)
        have h2 : t * -dm ≤ c * m := by
          have := mul_le_mul_of_nonneg_right h (neg_nonneg.mpr hdm.le)
          rwa [div_mul_cancel₀ _ (neg_pos.mpr hdm).ne'] at this
        rw [ifNeg (fun hh => hh.2.2 hm)]
        apply (min_le_right _ _).trans
        nlinarith [hfl.trans hm.le]
      · rw [ifPos ⟨hdm, hlow, hm⟩, zero_sub]
        by_cases hm0 : 0 ≤ m
        · rw [pos_of_nonneg hm0]
          apply (min_le_right _ _).trans
          have : t * c ≤ 1 := by nlinarith
          nlinarith
        · rw [pos_of_nonpos (not_le.mp hm0).le]
          apply (min_le_left _ _).trans
          simp
    · rw [ifNeg (fun hh => hlow hh.2.1)]
      apply (min_le_right _ _).trans
      nlinarith [not_lt.mp hlow]
  · rw [ifNeg (fun hh => hdm hh.1)]
    apply (min_le_left _ _).trans
    nlinarith [not_lt.mp hdm]

/-- **S4 with Appleyard's pressure chop**: any line-search factor `t ≤ chopAlpha (alphaOf c masses) chops` keeps masses safe. -/
theorem stepLimit_trial_mass {c : α} (hc0 : 0 < c) (hc1 : c ≤ 1) (masses : List (α × α × α))
    (hflAll : ∀ p ∈ masses, 0 ≤ p.1) (chops : List (α × α)) (hroom : ∀ p ∈ chops, 0 < p.1)
    {floor m dm : α} (hp : (floor, m, dm) ∈ masses) {t : α}
    (ht0 : 0 ≤ t) (ht : t ≤ chopAlpha (alphaOf c masses) chops) :
    min m 0 ≤ m + t * dampedStep c floor m dm := by
  have ha0 := alphaOf_pos hc0 masses hflAll
  obtain ⟨_, hle⟩ := chopAlpha_bounds ha0 chops hroom
  exact trial_mass hc0.le hc1 masses hp (hflAll _ hp) ht0 (ht.trans hle)

/-- **S4 for active-set overshoot pinning (`OVERSHOOT`)**: pinning an overdrawn row to `-c * max(0, m)` (`0 ≤ c ≤ 1`)
keeps its mass at or above `min m 0` for any `t ∈ [0, 1]`. -/
theorem activePin_trial_mass {c : α} (hc0 : 0 ≤ c) (hc1 : c ≤ 1) (floor overshoot m dm : α)
    {t : α} (_ht0 : 0 ≤ t) (ht1 : t ≤ 1) (hpin : dm < 0 ∧ m + dm < 0 ∧ (¬ floor < m ∨ overshoot * m < 0 - dm)) :
    min m 0 ≤ m + t * activePinStep c floor overshoot m dm := by
  unfold activePinStep
  rw [ifPos hpin, zero_sub]
  by_cases hm0 : 0 ≤ m
  · rw [pos_of_nonneg hm0]
    apply (min_le_right _ _).trans
    have : t * c ≤ 1 := by nlinarith
    nlinarith
  · rw [pos_of_nonpos (not_le.mp hm0).le]
    apply (min_le_left _ _).trans
    simp

/-! ### Sub-steps sized as they go, and the time a step covers -/

/-- **A step never covers more than its time, and never goes back**: whatever converged, from t it ends between t
and dt. -/
theorem adaptive_bounds (ok : α → α → Bool) (dt hMin : α) (n : Nat) {t h : α} (ht : t ≤ dt) (hh : 0 ≤ h) :
    t ≤ adaptive ok dt hMin n t h ∧ adaptive ok dt hMin n t h ≤ dt := by
  induction n generalizing t h with
  | zero => exact ⟨le_refl t, ht⟩
  | succ n ih =>
    have hm : 0 ≤ min h (dt - t) := le_min hh (sub_nonneg.2 ht)
    have hm' : min h (dt - t) ≤ dt - t := min_le_right _ _
    unfold adaptive
    by_cases h1 : ¬ t < dt
    · rw [ifPos h1]
      exact ⟨le_refl t, ht⟩
    · rw [ifNeg h1, min2_eq_min]
      by_cases h2 : ok t (min h (dt - t)) = true
      · rw [ifPos h2]
        have r := ih (t := t + min h (dt - t)) (h := min h (dt - t) + min h (dt - t)) (by linarith) (by linarith)
        exact ⟨by linarith [r.1], r.2⟩
      · rw [ifNeg h2]
        by_cases h3 : min h (dt - t) / (1 + 1) < hMin
        · rw [ifPos h3]
          exact ⟨le_refl t, ht⟩
        · rw [ifNeg h3]
          exact ih ht (div_nonneg hm (by norm_num))

/-- **S5 with `GROW_AFTER`, `hBad`, and `OutOfTime` early stop**: still stays strictly within `[t, dt]`. -/
theorem adaptiveGrow_bounds (ok budgetOk : α → α → Bool) (dt hMin : α) (growAfter n : Nat)
    {t h : α} (ht : t ≤ dt) (hh : 0 ≤ h) (streak : Nat) (hBad : Option α) :
    t ≤ adaptiveGrow ok budgetOk dt hMin growAfter n t h streak hBad ∧
    adaptiveGrow ok budgetOk dt hMin growAfter n t h streak hBad ≤ dt := by
  induction n generalizing t h streak hBad with
  | zero => exact ⟨le_refl t, ht⟩
  | succ n ih =>
    have hm : 0 ≤ min h (dt - t) := le_min hh (sub_nonneg.2 ht)
    have hm' : min h (dt - t) ≤ dt - t := min_le_right _ _
    unfold adaptiveGrow
    by_cases h1 : ¬ t < dt
    · rw [ifPos h1]
      exact ⟨le_refl t, ht⟩
    · rw [ifNeg h1, min2_eq_min]
      by_cases hb : (!budgetOk t (min h (dt - t))) = true
      · rw [ifPos hb]
        exact ⟨le_refl t, ht⟩
      · rw [ifNeg hb]
        by_cases h2 : ok t (min h (dt - t)) = true
        · rw [ifPos h2]
          dsimp only
          set hNext : α := if decide (growAfter ≤ streak + 1) = true then
              match hBad with
              | some b => if min h (dt - t) + min h (dt - t) < b then min h (dt - t) + min h (dt - t) else min h (dt - t)
              | none => min h (dt - t) + min h (dt - t)
              else min h (dt - t)
          have hh' : 0 ≤ hNext := by
            dsimp only [hNext]
            split_ifs
            · cases hBad with
              | none => dsimp only; linarith
              | some b => dsimp only; split_ifs <;> linarith
            · linarith
          have r := ih (t := t + min h (dt - t)) (h := hNext) (by linarith) hh'
            (if decide (growAfter ≤ streak + 1) = true then 0 else streak + 1) hBad
          exact ⟨le_trans (by linarith) r.1, r.2⟩
        · rw [ifNeg h2]
          by_cases h3 : min h (dt - t) / (1 + 1) < hMin
          · rw [ifPos h3]
            exact ⟨le_refl t, ht⟩
          · rw [ifNeg h3]
            exact ih ht (div_nonneg hm (by norm_num)) 0 (some (min h (dt - t)))

/-- **Where every solve converges, two halves cover the step.** -/
theorem adaptive_all (dt hMin : α) (n : Nat) (hdt : 0 < dt) :
    adaptive (fun _ _ => true) dt hMin (n + 3) 0 (dt / (1 + 1)) = dt := by
  have hhalf : dt / (1 + 1) = dt / 2 := by norm_num
  have e1 : min (dt / (1 + 1)) (dt - 0) = dt / 2 := by rw [hhalf]; exact min_eq_left (by linarith [half_pos hdt])
  have e2 : min (dt / 2 + dt / 2) (dt - (0 + dt / 2)) = dt / 2 := by
    have e : dt - (0 + dt / 2) = dt / 2 := by ring
    rw [e]
    exact min_eq_right (by linarith [half_pos hdt])
  have e3 : (0 : α) + dt / 2 + dt / 2 = dt := by ring
  have hlt : ¬ (¬ (0 : α) < dt) := not_not.mpr hdt
  have hlt2 : ¬ (¬ (0 : α) + dt / 2 < dt) := not_not.mpr (by linarith [half_pos hdt])
  unfold adaptive
  rw [ifNeg hlt, min2_eq_min, ifPos rfl, e1]
  unfold adaptive
  rw [ifNeg hlt2, min2_eq_min, ifPos rfl, e2, e3]
  unfold adaptive
  rw [ifPos (lt_irrefl dt)]

/-- **No time is lost unseen** (foreground single tick): the tick's time plus what was owed is what the step covered,
plus what is owed after, plus what was dropped; and what is owed stays between 0 and the cap. -/
theorem owed_books {dt owed cap done : α} (hc : 0 ≤ cap)
    (hd : done ≤ (owedAfter dt owed cap done).1) :
    dt + owed = done + (owedAfter dt owed cap done).2.1 + (owedAfter dt owed cap done).2.2 ∧
    0 ≤ (owedAfter dt owed cap done).2.1 ∧ (owedAfter dt owed cap done).2.1 ≤ cap ∧
    (owedAfter dt owed cap done).1 ≤ 2 * dt := by
  simp only [owedAfter, min2_eq_min] at hd ⊢
  have hm : min owed dt ≤ owed := min_le_left _ _
  have hm2 : min owed dt ≤ dt := min_le_right _ _
  have hmax : pos (dt + min owed dt - done) = dt + min owed dt - done := pos_of_nonneg (by linarith)
  rw [hmax]
  have hsum : ∀ o : α, min o cap + pos (o - cap) = o := by
    intro o
    rcases le_total o cap with h | h
    · rw [min_eq_left h, pos_of_nonpos (by linarith)]; ring
    · rw [min_eq_right h, pos_of_nonneg (by linarith)]; ring
  refine ⟨?_, le_min (by linarith) hc, min_le_right _ _, by linarith⟩
  have := hsum (owed - (dt + min owed dt - dt) + (dt + min owed dt - done))
  linarith

/-- Strengthened S6: when `0 ≤ owed` and `0 ≤ dt`, the foreground step always asks for at least `dt`. -/
theorem owed_ask_ge {dt owed cap done : α} (hdt : 0 ≤ dt) (ho : 0 ≤ owed) :
    dt ≤ (owedAfter dt owed cap done).1 := by
  simp only [owedAfter, min2_eq_min]
  linarith [le_min ho hdt]

/--
**Full two-mode S6 (`CoreStep.begin` + `CoreStep.finish`)**:
Covers both foreground (`bg = false`) and background (`bg = true`) steps, multi-tick waits (`ticks >= 1`, `1 <= span <= ticks`),
and `!sane` / `!finite` discards (`doneEff = if sane then done else 0`):
1. Exact time conservation: `ticks * dt + owed = doneEff + owedOut + droppedOut` (no silent `OWED_MAX` clipping!).
2. Non-negative, capped `owed`: `0 ≤ owedOut ∧ owedOut ≤ cap` (forbidding background steps from driving `owed < 0`!).
3. Positive step length: `dt ≤ ask` (forbidding negative `dt` on return to foreground!).
4. Upper step bound: `ask ≤ (if bg then span else 2) * dt`.
-/
theorem coreStep_books {bg : Bool} {dt owed cap done : α} {ticks span : Nat} {sane : Bool}
    (hdt : 0 ≤ dt) (ho0 : 0 ≤ owed) (hoc : owed ≤ cap) (hticks : 1 ≤ ticks)
    (hspan1 : 1 ≤ span) (hspant : span ≤ ticks)
    (_hdone0 : 0 ≤ done) (hd : (if sane then done else 0) ≤ (coreStepBooks bg dt owed cap ticks span done sane).1) :
    (ticks : α) * dt + owed =
        (if sane then done else 0) + (coreStepBooks bg dt owed cap ticks span done sane).2.1
          + (coreStepBooks bg dt owed cap ticks span done sane).2.2 ∧
    0 ≤ (coreStepBooks bg dt owed cap ticks span done sane).2.1 ∧
    (coreStepBooks bg dt owed cap ticks span done sane).2.1 ≤ cap ∧
    dt ≤ (coreStepBooks bg dt owed cap ticks span done sane).1 ∧
    (coreStepBooks bg dt owed cap ticks span done sane).1 ≤ (if bg then (span : α) else 2) * dt := by
  have hc : 0 ≤ cap := ho0.trans hoc
  have hsum : ∀ o : α, min o cap + pos (o - cap) = o := by
    intro o
    rcases le_total o cap with h | h
    · rw [min_eq_left h, pos_of_nonpos (by linarith)]; ring
    · rw [min_eq_right h, pos_of_nonneg (by linarith)]; ring
  cases bg
  · -- Foreground (bg = false)
    simp only [coreStepBooks, Bool.false_eq_true, ↓reduceIte, min2_eq_min, natMul_eq_mul] at hd ⊢
    set doneEff : α := if sane = true then done else 0
    have htm1 : ((ticks - 1 : Nat) : α) = (ticks : α) - 1 := by
      rw [Nat.cast_sub hticks, Nat.cast_one]
    have htm1_nn : (0 : α) ≤ (ticks - 1 : Nat) := Nat.cast_nonneg _
    set owed1 : α := owed + ((ticks - 1 : Nat) : α) * dt
    have ho1_nn : 0 ≤ owed1 := by nlinarith
    set owedC : α := min owed1 cap
    have hoC_nn : 0 ≤ owedC := le_min ho1_nn hc
    have hpre : owedC + pos (owed1 - cap) = owed1 := hsum owed1
    have hmin_le1 : min owedC dt ≤ owedC := min_le_left _ _
    have hmin_le2 : min owedC dt ≤ dt := min_le_right _ _
    have hmin_nn : 0 ≤ min owedC dt := le_min hoC_nn hdt
    have hpos_done : pos (dt + min owedC dt - doneEff) = dt + min owedC dt - doneEff :=
      pos_of_nonneg (by linarith)
    rw [hpos_done]
    set owed2 : α := owedC - (dt + min owedC dt - dt) + (dt + min owedC dt - doneEff)
    have hpost : min owed2 cap + pos (owed2 - cap) = owed2 := hsum owed2
    have htm_eq : (ticks : α) * dt = dt + ((ticks - 1 : Nat) : α) * dt := by rw [htm1]; ring
    refine ⟨?_, le_min (by linarith) hc, min_le_right _ _, by linarith, by linarith⟩
    linarith
  · -- Background (bg = true)
    simp only [coreStepBooks, ↓reduceIte, natMul_eq_mul] at hd ⊢
    set doneEff : α := if sane = true then done else 0
    have hpos_done : pos ((span : α) * dt - doneEff) = (span : α) * dt - doneEff :=
      pos_of_nonneg (by linarith)
    rw [hpos_done]
    have hsub : ((ticks - span : Nat) : α) = (ticks : α) - (span : α) := Nat.cast_sub hspant
    have hspan_ge1 : (1 : α) ≤ (span : α) := by exact_mod_cast hspan1
    refine ⟨?_, ho0, hoc, ?_, le_rfl⟩
    · rw [hsub]; ring
    · nlinarith

end FluidSpec.Step
