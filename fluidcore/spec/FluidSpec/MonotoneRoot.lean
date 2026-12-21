import Mathlib
/-
Reusable 1D monotone-root theorems (existence and uniqueness on a closed bracket).
Used by `FluidSpec.Split` (phase split roots X and lam) and by Stage 2's `MnaSpec` (`PvCurve.solve`).
-/
namespace FluidSpec.MonotoneRoot

/-- A strictly increasing function on a domain hits any target value at most once. -/
theorem unique_of_strictMonoOn {f : ℝ → ℝ} {D : Set ℝ} {y x₁ x₂ : ℝ}
    (hm : StrictMonoOn f D) (hx₁ : x₁ ∈ D) (hx₂ : x₂ ∈ D) (h₁ : f x₁ = y) (h₂ : f x₂ = y) :
    x₁ = x₂ := by
  rcases lt_trichotomy x₁ x₂ with h | h | h
  · have := hm hx₁ hx₂ h; linarith
  · exact h
  · have := hm hx₂ hx₁ h; linarith

/-- A strictly decreasing function on a domain hits any target value at most once. -/
theorem unique_of_strictAntiOn {f : ℝ → ℝ} {D : Set ℝ} {y x₁ x₂ : ℝ}
    (ha : StrictAntiOn f D) (hx₁ : x₁ ∈ D) (hx₂ : x₂ ∈ D) (h₁ : f x₁ = y) (h₂ : f x₂ = y) :
    x₁ = x₂ := by
  rcases lt_trichotomy x₁ x₂ with h | h | h
  · have := ha hx₁ hx₂ h; linarith
  · exact h
  · have := ha hx₂ hx₁ h; linarith

/-- A continuous function crossing `y` upward on `[lo, hi]` has a root in `[lo, hi]`. -/
theorem exists_of_continuousOn_up {f : ℝ → ℝ} {lo hi y : ℝ}
    (hle : lo ≤ hi) (hc : ContinuousOn f (Set.Icc lo hi)) (hlo : f lo ≤ y) (hhi : y ≤ f hi) :
    ∃ x ∈ Set.Icc lo hi, f x = y :=
  intermediate_value_Icc hle hc ⟨hlo, hhi⟩

/-- A continuous function crossing `y` downward on `[lo, hi]` has a root in `[lo, hi]`. -/
theorem exists_of_continuousOn_down {f : ℝ → ℝ} {lo hi y : ℝ}
    (hle : lo ≤ hi) (hc : ContinuousOn f (Set.Icc lo hi)) (hlo : y ≤ f lo) (hhi : f hi ≤ y) :
    ∃ x ∈ Set.Icc lo hi, f x = y :=
  intermediate_value_Icc' hle hc ⟨hhi, hlo⟩

/-- Combined existence and uniqueness for a continuous, strictly increasing function on `[lo, hi]`. -/
theorem exists_unique_up {f : ℝ → ℝ} {lo hi y : ℝ}
    (hle : lo ≤ hi) (hc : ContinuousOn f (Set.Icc lo hi)) (hm : StrictMonoOn f (Set.Icc lo hi))
    (hlo : f lo ≤ y) (hhi : y ≤ f hi) :
    ∃! x, x ∈ Set.Icc lo hi ∧ f x = y := by
  obtain ⟨x, hx, hfx⟩ := exists_of_continuousOn_up hle hc hlo hhi
  exact ⟨x, ⟨hx, hfx⟩, fun x' ⟨hx', hfx'⟩ => unique_of_strictMonoOn hm hx' hx hfx' hfx⟩

/-- Combined existence and uniqueness for a continuous, strictly decreasing function on `[lo, hi]`. -/
theorem exists_unique_down {f : ℝ → ℝ} {lo hi y : ℝ}
    (hle : lo ≤ hi) (hc : ContinuousOn f (Set.Icc lo hi)) (ha : StrictAntiOn f (Set.Icc lo hi))
    (hlo : y ≤ f lo) (hhi : f hi ≤ y) :
    ∃! x, x ∈ Set.Icc lo hi ∧ f x = y := by
  obtain ⟨x, hx, hfx⟩ := exists_of_continuousOn_down hle hc hlo hhi
  exact ⟨x, ⟨hx, hfx⟩, fun x' ⟨hx', hfx'⟩ => unique_of_strictAntiOn ha hx' hx hfx' hfx⟩

end FluidSpec.MonotoneRoot
