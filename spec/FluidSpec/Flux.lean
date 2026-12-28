import Mathlib
/-
What an edge carries. Network.flux builds each edge's flows from two streams (Network.streams), the shares each end
draws (NodeFluid.draw), conduction between the two nodes and the exchange of liquid for gas through an opening. Here
are the shapes of those pieces over the real numbers: signs, sums, what is zero at rest, what mirrors what. They say
that the flows are what the model means, not that the Java computes them (FluxShapeTest checks the Java in doubles
for what these lemmas assume of the fluids: shares not negative and summing to at most 1, windows in [0, 1]).
-/
namespace FluidSpec.Flux
open Finset

set_option linter.unusedSectionVars false

/-! ### The two streams of a pipe -/

/-- ln(1 + e^x): 0 far below zero, x far above. -/
noncomputable def softplus (x : ℝ) : ℝ := Real.log (1 + Real.exp x)

theorem softplus_pos (x : ℝ) : 0 < softplus x :=
  Real.log_pos (by linarith [Real.exp_pos x])

theorem softplus_gt (x : ℝ) : x < softplus x := by
  have h : Real.log (Real.exp x) < Real.log (1 + Real.exp x) :=
    Real.log_lt_log (Real.exp_pos x) (by linarith)
  rwa [Real.log_exp] at h

theorem softplus_le_exp (x : ℝ) : softplus x ≤ Real.exp x := by
  have h := Real.log_le_sub_one_of_pos (show 0 < 1 + Real.exp x by linarith [Real.exp_pos x])
  unfold softplus
  linarith

/-- The streams' mirror law: softplus(-x) = softplus(x) - x. -/
theorem softplus_neg (x : ℝ) : softplus (-x) = softplus x - x := by
  unfold softplus
  have hx : Real.exp x ≠ 0 := (Real.exp_pos x).ne'
  have h : 1 + Real.exp (-x) = (1 + Real.exp x) / Real.exp x := by
    rw [Real.exp_neg]
    field_simp
    ring
  rw [h, Real.log_div (by linarith [Real.exp_pos x]) hx, Real.log_exp]

/-- Java's softplus below its upper cut: e^x under -37 (where ln(1 + e^x) equals e^x to 0 ULPs in IEEE-754 double). -/
noncomputable def spCode (x : ℝ) : ℝ := if x < -37 then Real.exp x else softplus x

theorem spCode_gt (x : ℝ) : x < spCode x := by
  unfold spCode
  by_cases h : x < -37
  · simp only [h, ↓reduceIte]
    linarith [Real.exp_pos x]
  · simp only [h, ↓reduceIte]
    exact softplus_gt x

theorem spCode_pos (x : ℝ) : 0 < spCode x := by
  unfold spCode
  by_cases h : x < -37
  · simp only [h, ↓reduceIte]
    exact Real.exp_pos x
  · simp only [h, ↓reduceIte]
    exact softplus_pos x

/-- `Network.streams` for a pipe of conductance g with the band S (SPLIT_DP) at the pressure difference dp:
(q+ from a, q- from b). More than 37 bands up there is no return stream (e^-37 < 0.5 ulp(1) in IEEE-754 double). -/
noncomputable def streams (g S dp : ℝ) : ℝ × ℝ :=
  if 37 < dp / S then (g * dp, 0)
  else (g * S * spCode (dp / S), g * S * spCode (dp / S) - g * dp)

/-- The streams as the model means them, without the cuts. -/
noncomputable def smooth (g S dp : ℝ) : ℝ × ℝ :=
  (g * S * softplus (dp / S), g * S * softplus (dp / S) - g * dp)

/-- **Cancellation-free positive-side identity**: computing `q- = g S softplus(-dp / S)` and `q+ = g dp + q-` equals
`smooth g S dp` identically over `ℝ`, while avoiding `qp - g * dp` cancellation in IEEE-754 double for `0 < dp/S ≤ 37`. -/
theorem streams_pos_cancel_free {S : ℝ} (hS : S ≠ 0) (g dp : ℝ) :
    (g * dp + g * S * softplus (-(dp / S)), g * S * softplus (-(dp / S))) = smooth g S dp := by
  unfold smooth
  rw [softplus_neg]
  have hdp : g * S * (dp / S) = g * dp := by field_simp
  ext <;> dsimp only <;> linarith [mul_sub (g * S) (softplus (dp / S)) (dp / S), hdp]

/-- **The net flow is g dp**, exactly, whatever the streams. -/
theorem streams_net (g S dp : ℝ) : (streams g S dp).1 - (streams g S dp).2 = g * dp := by
  unfold streams
  by_cases h : 37 < dp / S
  · simp only [h, ↓reduceIte]
    ring
  · simp only [h, ↓reduceIte]
    ring

/-- **Neither stream is negative.** (So each end sends only its own draw.) -/
theorem streams_nonneg {g S : ℝ} (hg : 0 ≤ g) (hS : 0 < S) (dp : ℝ) :
    0 ≤ (streams g S dp).1 ∧ 0 ≤ (streams g S dp).2 := by
  have hdp : dp = S * (dp / S) := by field_simp
  unfold streams
  by_cases h : 37 < dp / S
  · simp only [h, ↓reduceIte]
    have : 0 ≤ dp := by
      rw [hdp]
      exact mul_nonneg hS.le (by linarith)
    exact ⟨mul_nonneg hg this, le_refl 0⟩
  · simp only [h, ↓reduceIte]
    refine ⟨mul_nonneg (mul_nonneg hg hS.le) (spCode_pos _).le, ?_⟩
    have h1 : g * S * spCode (dp / S) - g * dp = g * S * (spCode (dp / S) - dp / S) := by
      conv_lhs => rw [hdp]
      have : S * (dp / S) / S = dp / S := by field_simp
      rw [this]
      ring
    rw [h1]
    exact mul_nonneg (mul_nonneg hg hS.le) (by linarith [spCode_gt (dp / S)])

/-- At rest each stream is g S ln 2: equal, so where both ends draw the same nothing moves. -/
theorem streams_rest (g S : ℝ) : streams g S 0 = (g * S * Real.log 2, g * S * Real.log 2) := by
  unfold streams spCode softplus
  simp only [zero_div, Real.exp_zero, mul_zero, sub_zero]
  norm_num

/-- **The cuts cost at most g S e^-37** in either stream (< 0.5 ulp(1) of g S; both streams move by the same, the net
flow by nothing). -/
theorem streams_close {g S : ℝ} (hg : 0 ≤ g) (hS : 0 < S) (dp : ℝ) :
    |(streams g S dp).1 - (smooth g S dp).1| ≤ g * S * Real.exp (-37) ∧
    (streams g S dp).2 - (smooth g S dp).2 = (streams g S dp).1 - (smooth g S dp).1 := by
  have hgS : 0 ≤ g * S := mul_nonneg hg hS.le
  have hdp : dp = S * (dp / S) := by field_simp
  refine ⟨?_, ?_⟩
  · unfold streams smooth
    by_cases h : 37 < dp / S
    · simp only [h, ↓reduceIte]
      have h1 : g * dp - g * S * softplus (dp / S) = -(g * S * softplus (-(dp / S))) := by
        rw [softplus_neg]
        conv_lhs => rw [hdp]
        have : S * (dp / S) / S = dp / S := by field_simp
        rw [this]
        ring
      rw [h1, abs_neg, abs_of_nonneg (mul_nonneg hgS (softplus_pos _).le)]
      refine mul_le_mul_of_nonneg_left ?_ hgS
      exact (softplus_le_exp _).trans (Real.exp_le_exp.2 (by linarith))
    · simp only [h, ↓reduceIte]
      unfold spCode
      by_cases h2 : dp / S < -37
      · simp only [h2, ↓reduceIte]
        rw [← mul_sub, abs_of_nonneg (mul_nonneg hgS (by linarith [softplus_le_exp (dp / S)]))]
        refine mul_le_mul_of_nonneg_left ?_ hgS
        have := softplus_pos (dp / S)
        have := Real.exp_le_exp.2 h2.le
        linarith
      · simp only [h2, ↓reduceIte, sub_self, abs_zero]
        exact mul_nonneg hgS (Real.exp_pos _).le
  · have h1 := streams_net g S dp
    have h2 : (smooth g S dp).1 - (smooth g S dp).2 = g * dp := by
      unfold smooth
      ring
    linarith

/-- The smooth streams mirror exactly: turned round, an edge's q+ is its q-. -/
theorem smooth_mirror {S : ℝ} (hS : S ≠ 0) (g dp : ℝ) : (smooth g S (-dp)).1 = (smooth g S dp).2 := by
  unfold smooth
  have h : -dp / S = -(dp / S) := neg_div S dp
  rw [show (g * S * softplus (-dp / S), g * S * softplus (-dp / S) - g * -dp).1 = g * S * softplus (-dp / S) from rfl,
    show (g * S * softplus (dp / S), g * S * softplus (dp / S) - g * dp).2 = g * S * softplus (dp / S) - g * dp from rfl,
    h, softplus_neg]
  have : g * S * (dp / S) = g * dp := by field_simp
  linarith [this, mul_sub (g * S) (softplus (dp / S)) (dp / S)]

/-- **The coded streams mirror to within 2 g S e^-37**, and exactly within 37 bands of rest. -/
theorem streams_mirror {g S : ℝ} (hg : 0 ≤ g) (hS : 0 < S) (dp : ℝ) :
    |(streams g S (-dp)).1 - (streams g S dp).2| ≤ 2 * (g * S * Real.exp (-37)) := by
  have a := (streams_close hg hS (-dp)).1
  have b := streams_close hg hS dp
  have m := smooth_mirror hS.ne' g dp
  rw [← b.2] at b
  have e : (streams g S (-dp)).1 - (streams g S dp).2 =
      ((streams g S (-dp)).1 - (smooth g S (-dp)).1) - ((streams g S dp).2 - (smooth g S dp).2) := by
    rw [m]
    ring
  rw [e]
  have b1 := b.1
  calc |(streams g S (-dp)).1 - (smooth g S (-dp)).1 - ((streams g S dp).2 - (smooth g S dp).2)|
      ≤ |(streams g S (-dp)).1 - (smooth g S (-dp)).1| + |(streams g S dp).2 - (smooth g S dp).2| := abs_sub _ _
    _ ≤ 2 * (g * S * Real.exp (-37)) := by linarith

theorem streams_mirror_band {g S : ℝ} (hS : 0 < S) {dp : ℝ} (hlo : -37 ≤ dp / S) (hhi : dp / S ≤ 37) :
    (streams g S (-dp)).1 = (streams g S dp).2 := by
  have h : -dp / S = -(dp / S) := neg_div S dp
  have e1 : streams g S (-dp) = smooth g S (-dp) := by
    unfold streams smooth spCode
    have n1 : ¬ 37 < -dp / S := by rw [h]; linarith
    have n2 : ¬ -dp / S < -37 := by rw [h]; linarith
    simp only [n1, n2, ↓reduceIte]
  have e2 : streams g S dp = smooth g S dp := by
    unfold streams smooth spCode
    have n1 : ¬ 37 < dp / S := by linarith
    have n2 : ¬ dp / S < -37 := by linarith
    simp only [n1, n2, ↓reduceIte]
  rw [e1, e2]
  exact smooth_mirror hS.ne' g dp

/-! ### A check valve's stream -/

/-- The slope of softplus: 1 / (1 + e^-x). -/
noncomputable def sigm (x : ℝ) : ℝ := 1 / (1 + Real.exp (-x))

theorem sigm_pos (x : ℝ) : 0 < sigm x := by
  unfold sigm
  have := Real.exp_pos (-x)
  positivity

theorem sigm_lt_one (x : ℝ) : sigm x < 1 := by
  unfold sigm
  have := Real.exp_pos (-x)
  rw [div_lt_one (by positivity)]
  linarith

theorem softplus_mono {x y : ℝ} (h : x ≤ y) : softplus x ≤ softplus y := by
  unfold softplus
  exact Real.log_le_log (by linarith [Real.exp_pos x]) (by linarith [Real.exp_le_exp.2 h])

/-- e^(s d) lies under the chord from 1 to e^d. -/
theorem exp_chord {s : ℝ} (d : ℝ) (h0 : 0 ≤ s) (h1 : s ≤ 1) :
    Real.exp (s * d) ≤ (1 - s) + s * Real.exp d := by
  have a : Real.exp (s * d) * (1 + (d - s * d)) ≤ Real.exp d := by
    have h := Real.add_one_le_exp (d - s * d)
    have e : Real.exp d = Real.exp (s * d) * Real.exp (d - s * d) := by
      rw [← Real.exp_add]
      ring_nf
    rw [e]
    exact mul_le_mul_of_nonneg_left (by linarith) (Real.exp_pos _).le
  have b : Real.exp (s * d) * (1 + (0 - s * d)) ≤ 1 := by
    have h := Real.add_one_le_exp (-(s * d))
    have e : Real.exp (s * d) * Real.exp (-(s * d)) = 1 := by
      rw [← Real.exp_add]
      simp
    rw [← e]
    exact mul_le_mul_of_nonneg_left (by linarith) (Real.exp_pos _).le
  have key : Real.exp (s * d) =
      s * (Real.exp (s * d) * (1 + (d - s * d))) + (1 - s) * (Real.exp (s * d) * (1 + (0 - s * d))) := by ring
  have a' := mul_le_mul_of_nonneg_left a h0
  have b' := mul_le_mul_of_nonneg_left b (sub_nonneg.2 h1)
  linarith

/-- **softplus lies above its tangents** (it is convex). -/
theorem softplus_tangent (y0 y : ℝ) : softplus y0 + sigm y0 * (y - y0) ≤ softplus y := by
  have hs0 : 0 ≤ sigm y0 := (sigm_pos y0).le
  have hs1 : sigm y0 ≤ 1 := (sigm_lt_one y0).le
  have hA : 0 < 1 + Real.exp y0 := by linarith [Real.exp_pos y0]
  have hse : sigm y0 * (1 + Real.exp y0) = Real.exp y0 := by
    unfold sigm
    rw [Real.exp_neg]
    have := (Real.exp_pos y0).ne'
    field_simp
    ring
  have c := mul_le_mul_of_nonneg_left (exp_chord (y - y0) hs0 hs1) hA.le
  have e : Real.exp y = Real.exp y0 * Real.exp (y - y0) := by
    rw [← Real.exp_add]
    ring_nf
  have h : (1 + Real.exp y0) * Real.exp (sigm y0 * (y - y0)) ≤ 1 + Real.exp y := by
    have i : (1 + Real.exp y0) * ((1 - sigm y0) + sigm y0 * Real.exp (y - y0)) =
        1 + Real.exp y0 * Real.exp (y - y0) := by
      linear_combination (Real.exp (y - y0) - 1) * hse
    rw [e, ← i]
    exact c
  have l := Real.log_le_log (mul_pos hA (Real.exp_pos _)) h
  rw [Real.log_mul hA.ne' (Real.exp_pos _).ne', Real.log_exp] at l
  unfold softplus
  exact l

/-- Java's softplus with both cuts (`Network.spc`): x itself above 37. -/
noncomputable def spc (x : ℝ) : ℝ := if 37 < x then x else spCode x

/-- CRACK: a check valve's stream starts one band above balance. -/
def crack : ℝ := 1

/-- `Network.checkSp`: softplus(x - CRACK) less its tangent at 0, rescaled to the pipe's slope far above. -/
noncomputable def checkSp (x : ℝ) : ℝ :=
  if x ≤ 0 then 0 else (spc (x - crack) - spc (-crack) - sigm (-crack) * x) / (1 - sigm (-crack))

/-- How far a check valve's stream lags a pipe's far above balance, in bands (about 1.8). -/
noncomputable def checkLag : ℝ := (1 + softplus (-1)) / (1 - sigm (-1))

/-- **The check valve's shape**: nothing at or under balance, exactly; never negative, never more than a pipe's
flow, and never more than checkLag behind it. -/
theorem checkSp_spec (x : ℝ) :
    (x ≤ 0 → checkSp x = 0) ∧ 0 ≤ checkSp x ∧ checkSp x ≤ max 0 x ∧ x - checkLag ≤ checkSp x := by
  have hD : 0 < 1 - sigm (-1) := by linarith [sigm_lt_one (-1)]
  have hL : 0 < softplus (-1) := softplus_pos _
  have hlag : 0 < checkLag := by
    unfold checkLag
    positivity
  have hm : spc (-1) = softplus (-1) := by
    unfold spc spCode
    norm_num
  rcases le_or_gt x 0 with hx | hx
  · have h0 : checkSp x = 0 := by
      unfold checkSp
      simp only [hx, ↓reduceIte]
    refine ⟨fun _ => h0, ?_, ?_, ?_⟩
    · rw [h0]
    · rw [h0]
      exact le_max_left 0 x
    · rw [h0]
      linarith
  · have hv : checkSp x = (spc (x - 1) - softplus (-1) - sigm (-1) * x) / (1 - sigm (-1)) := by
      unfold checkSp crack
      simp only [not_le.2 hx, ↓reduceIte, hm]
    have hlagx : x - checkLag = ((1 - sigm (-1)) * x - (1 + softplus (-1))) / (1 - sigm (-1)) := by
      unfold checkLag
      field_simp
    refine ⟨fun h => absurd h (not_le.2 hx), ?_, ?_, ?_⟩
    · rw [hv]
      refine div_nonneg ?_ hD.le
      by_cases h : 37 < x - 1
      · have e : spc (x - 1) = x - 1 := by
          unfold spc
          simp only [h, ↓reduceIte]
        have hL1 : softplus (-1) ≤ 1 := (softplus_le_exp _).trans (Real.exp_le_one_iff.2 (by norm_num))
        have hs : sigm (-1) ≤ 1 / 2 := by
          unfold sigm
          rw [neg_neg, div_le_div_iff₀ (by positivity) (by norm_num)]
          linarith [Real.add_one_le_exp (1 : ℝ)]
        rw [e]
        nlinarith
      · have e : spc (x - 1) = softplus (x - 1) := by
          unfold spc spCode
          have : ¬ x - 1 < -37 := by linarith
          simp only [h, this, ↓reduceIte]
        have t := softplus_tangent (-1) (x - 1)
        rw [e]
        linarith
    · rw [hv, max_eq_right hx.le, div_le_iff₀ hD]
      by_cases h : 37 < x - 1
      · have e : spc (x - 1) = x - 1 := by
          unfold spc
          simp only [h, ↓reduceIte]
        rw [e]
        linarith
      · have e : spc (x - 1) = softplus (x - 1) := by
          unfold spc spCode
          have : ¬ x - 1 < -37 := by linarith
          simp only [h, this, ↓reduceIte]
        have n := softplus_neg (1 - x)
        have n1 := softplus_neg (1 : ℝ)
        have m := softplus_mono (show 1 - x ≤ 1 by linarith)
        rw [show -(1 - x) = x - 1 by ring] at n
        rw [e]
        linarith
    · rw [hv, hlagx]
      refine div_le_div_of_nonneg_right ?_ hD.le
      by_cases h : 37 < x - 1
      · have e : spc (x - 1) = x - 1 := by
          unfold spc
          simp only [h, ↓reduceIte]
        rw [e]
        linarith
      · have e : spc (x - 1) = softplus (x - 1) := by
          unfold spc spCode
          have : ¬ x - 1 < -37 := by linarith
          simp only [h, this, ↓reduceIte]
        rw [e]
        linarith [softplus_gt (x - 1)]

/-- `Network.streams` for a check valve: one forward stream g S checkSp(dp / S), and nothing back. (A hard
max(0, dp) put a kink where a valve sits balanced, and Newton stalled on it in the game's networks; a softplus
passed its tail g S e^(dp / S) through a shut valve, and a dead end behind one drained through it.) -/
noncomputable def checkStreams (g S dp : ℝ) : ℝ × ℝ := (g * S * checkSp (dp / S), 0)

/-- **A check valve passes nothing at or against balance**, exactly; forward it passes no more than a pipe would
and no less than a pipe at checkLag bands less; and nothing backward at all. -/
theorem checkStreams_spec {g S : ℝ} (hg : 0 ≤ g) (hS : 0 < S) (dp : ℝ) :
    (dp ≤ 0 → (checkStreams g S dp).1 = 0) ∧ 0 ≤ (checkStreams g S dp).1 ∧
    (checkStreams g S dp).1 ≤ g * max 0 dp ∧ g * (dp - checkLag * S) ≤ (checkStreams g S dp).1 ∧
    (checkStreams g S dp).2 = 0 := by
  obtain ⟨h0, hnn, hle, hlag⟩ := checkSp_spec (dp / S)
  have hgS : 0 ≤ g * S := mul_nonneg hg hS.le
  have hdp : S * (dp / S) = dp := by field_simp
  have e : (checkStreams g S dp).1 = g * S * checkSp (dp / S) := rfl
  refine ⟨fun h => ?_, ?_, ?_, ?_, rfl⟩
  · rw [e, h0 (div_nonpos_of_nonpos_of_nonneg h hS.le), mul_zero]
  · rw [e]
    exact mul_nonneg hgS hnn
  · rw [e]
    have h1 : S * max 0 (dp / S) = max 0 dp := by
      rw [mul_max_of_nonneg _ _ hS.le, mul_zero, hdp]
    calc g * S * checkSp (dp / S) ≤ g * S * max 0 (dp / S) := mul_le_mul_of_nonneg_left hle hgS
      _ = g * max 0 dp := by rw [mul_assoc, h1]
  · rw [e]
    calc g * (dp - checkLag * S) = g * S * (dp / S - checkLag) := by
          conv_lhs => rw [← hdp]
          ring
      _ ≤ g * S * checkSp (dp / S) := mul_le_mul_of_nonneg_left hlag hgS

/-! ### Pumps, regulators, turbines: one stream, shut exactly -/

theorem sigm_mono {x y : ℝ} (h : x ≤ y) : sigm x ≤ sigm y := by
  unfold sigm
  have hy := Real.exp_pos (-y)
  exact one_div_le_one_div_of_le (by positivity) (by linarith [Real.exp_le_exp.2 (neg_le_neg h)])

theorem spc_ge (x : ℝ) : x ≤ spc x := by
  unfold spc
  by_cases h : 37 < x
  · simp only [h, ↓reduceIte, le_refl]
  · simp only [h, ↓reduceIte]
    exact (spCode_gt x).le

theorem spc_pos (x : ℝ) : 0 < spc x := by
  unfold spc
  by_cases h : 37 < x
  · simp only [h, ↓reduceIte]
    linarith
  · simp only [h, ↓reduceIte]
    exact spCode_pos x

/-- Java's slope of softplus with both ±37 cuts (`Network.sgc`). -/
noncomputable def sgc (x : ℝ) : ℝ := if 37 < x then 1 else if x < -37 then Real.exp x else sigm x

theorem sgc_bounds (x : ℝ) : 0 ≤ sgc x ∧ sgc x ≤ 1 := by
  unfold sgc
  by_cases h1 : 37 < x
  · simp only [h1, ↓reduceIte]; exact ⟨zero_le_one, le_rfl⟩
  · simp only [h1, ↓reduceIte]
    by_cases h2 : x < -37
    · simp only [h2, ↓reduceIte]
      exact ⟨(Real.exp_pos x).le, Real.exp_le_one_iff.mpr (by linarith)⟩
    · simp only [h2, ↓reduceIte]
      exact ⟨(sigm_pos x).le, (sigm_lt_one x).le⟩

/-- `Network.checkSg`: checkSp's slope. -/
noncomputable def checkSg (x : ℝ) : ℝ :=
  if x ≤ 0 then 0 else (sgc (x - crack) - sigm (-crack)) / (1 - sigm (-crack))

theorem checkSg_bounds (x : ℝ) : 0 ≤ checkSg x ∧ checkSg x ≤ 1 := by
  have hD : 0 < 1 - sigm (-1) := by linarith [sigm_lt_one (-1)]
  unfold checkSg crack
  by_cases hx : x ≤ 0
  · simp only [hx, ↓reduceIte]
    exact ⟨le_refl 0, zero_le_one⟩
  · simp only [hx, ↓reduceIte]
    have lo : sigm (-1) ≤ sgc (x - 1) := by
      unfold sgc
      by_cases h : 37 < x - 1
      · simp only [h, ↓reduceIte]
        exact (sigm_lt_one _).le
      · have h2 : ¬ x - 1 < -37 := by linarith [not_le.1 hx]
        simp only [h, h2, ↓reduceIte]
        exact sigm_mono (by linarith [not_le.1 hx])
    have hi : sgc (x - 1) ≤ 1 := (sgc_bounds (x - 1)).2
    refine ⟨div_nonneg (by linarith) hD.le, ?_⟩
    rw [div_le_one hD]
    linarith

/-- `Network.checkGate`: checkSg squared, a gate from shut to open whose slope starts at 0 too. -/
noncomputable def checkGate (x : ℝ) : ℝ := checkSg x ^ 2

/-- **The gate** is shut at or under 0, exactly, and a share from 0 to 1 above. -/
theorem checkGate_spec (x : ℝ) : (x ≤ 0 → checkGate x = 0) ∧ 0 ≤ checkGate x ∧ checkGate x ≤ 1 := by
  obtain ⟨h0, h1⟩ := checkSg_bounds x
  unfold checkGate
  refine ⟨fun h => ?_, sq_nonneg _, pow_le_one₀ h0 h1⟩
  unfold checkSg
  simp only [h, ↓reduceIte, ne_eq, OfNat.ofNat_ne_zero, not_false_eq_true, zero_pow]

/-- `Network.checkRoot`: f^2 / (f + 1) of checkSp's f, the drive under a root law. -/
noncomputable def checkRoot (x : ℝ) : ℝ := checkSp x ^ 2 / (checkSp x + 1)

/-- **A root law's drive** is nothing at or under 0, exactly, never negative and never more than the difference. -/
theorem checkRoot_spec (x : ℝ) : (x ≤ 0 → checkRoot x = 0) ∧ 0 ≤ checkRoot x ∧ checkRoot x ≤ max 0 x := by
  obtain ⟨h0, hnn, hle, _⟩ := checkSp_spec x
  have hp : 0 < checkSp x + 1 := by linarith
  unfold checkRoot
  refine ⟨fun h => ?_, div_nonneg (sq_nonneg _) hp.le, ?_⟩
  · rw [h0 h]
    norm_num
  · refine le_trans ?_ hle
    rw [div_le_iff₀ hp]
    nlinarith

/-- `Network.pumpStreams`: a pump's one stream at the drive (the pressure difference along it plus the head of what
it lifts; negative: it pumps uphill), speed x qMax x the curve's root, softened over w of the shut-off head h0, x
the gate that shuts it past the shut-off head over the band S. -/
noncomputable def pumpFlow (speed qMax h0 w S drive : ℝ) : ℝ :=
  speed * qMax * Real.sqrt (w * spc ((1 + drive / h0) / w)) * checkGate ((h0 + drive) / S)

/-- **A pump passes nothing against its shut-off head or more**, exactly (so it lifts no closed vessel past it);
its flow is never negative, and never more than its curve's. -/
theorem pumpFlow_spec {speed qMax S : ℝ} (hs : 0 ≤ speed) (hq : 0 ≤ qMax) (hS : 0 < S) (h0 w drive : ℝ) :
    (drive ≤ -h0 → pumpFlow speed qMax h0 w S drive = 0) ∧ 0 ≤ pumpFlow speed qMax h0 w S drive ∧
    pumpFlow speed qMax h0 w S drive ≤ speed * qMax * Real.sqrt (w * spc ((1 + drive / h0) / w)) := by
  obtain ⟨g0, gnn, g1⟩ := checkGate_spec ((h0 + drive) / S)
  have hc : 0 ≤ speed * qMax * Real.sqrt (w * spc ((1 + drive / h0) / w)) :=
    mul_nonneg (mul_nonneg hs hq) (Real.sqrt_nonneg _)
  unfold pumpFlow
  refine ⟨fun h => ?_, mul_nonneg hc gnn, mul_le_of_le_one_right hc g1⟩
  rw [g0 (div_nonpos_of_nonpos_of_nonneg (by linarith) hS.le), mul_zero]

/-- `Network.regulatorFlow`'s drive. A reducing regulator: the lower of its set point and its inlet, less its
outlet. A relief regulator: its inlet less the higher of its set point and its outlet. The min and max are softened
over W. -/
noncomputable def regDrive (relief : Bool) (set W pa pb : ℝ) : ℝ :=
  if relief then pa - (set + W * spc ((pb - set) / W)) else set - W * spc ((set - pa) / W) - pb

theorem regDrive_le {W : ℝ} (hW : 0 < W) (relief : Bool) (set pa pb : ℝ) :
    regDrive relief set W pa pb ≤ if relief then pa - max set pb else min set pa - pb := by
  unfold regDrive
  cases relief
  · simp only [Bool.false_eq_true, ↓reduceIte]
    have h1 := mul_le_mul_of_nonneg_left (spc_ge ((set - pa) / W)) hW.le
    have h2 := mul_pos hW (spc_pos ((set - pa) / W))
    have e : W * ((set - pa) / W) = set - pa := by field_simp
    rw [e] at h1
    rcases le_total set pa with h | h
    · rw [min_eq_left h]
      linarith
    · rw [min_eq_right h]
      linarith
  · simp only [↓reduceIte]
    have h1 := mul_le_mul_of_nonneg_left (spc_ge ((pb - set) / W)) hW.le
    have h2 := mul_pos hW (spc_pos ((pb - set) / W))
    have e : W * ((pb - set) / W) = pb - set := by field_simp
    rw [e] at h1
    rcases le_total set pb with h | h
    · rw [max_eq_right h]
      linarith
    · rw [max_eq_left h]
      linarith

/-- A regulator's flow: a check valve's stream of its drive. -/
noncomputable def regulatorFlow (g S : ℝ) (relief : Bool) (set W pa pb : ℝ) : ℝ :=
  g * S * checkSp (regDrive relief set W pa pb / S)

/-- **A reducing regulator passes nothing once its outlet is at its set point**, or at its inlet's pressure,
exactly: it never lifts its outlet past either. Its flow is never negative. -/
theorem reducing_spec {g S W : ℝ} (hg : 0 ≤ g) (hS : 0 < S) (hW : 0 < W) (set pa pb : ℝ) :
    (min set pa ≤ pb → regulatorFlow g S false set W pa pb = 0) ∧ 0 ≤ regulatorFlow g S false set W pa pb ∧
    regulatorFlow g S false set W pa pb ≤ g * max 0 (min set pa - pb) := by
  have d := regDrive_le hW false set pa pb
  simp only [Bool.false_eq_true, ↓reduceIte] at d
  obtain ⟨c0, cnn, cle, _, _⟩ := checkStreams_spec hg hS (regDrive false set W pa pb)
  have e : regulatorFlow g S false set W pa pb = (checkStreams g S (regDrive false set W pa pb)).1 := rfl
  rw [e]
  refine ⟨fun h => c0 (by linarith), cnn, cle.trans ?_⟩
  exact mul_le_mul_of_nonneg_left (max_le_max (le_refl 0) d) hg

/-- **A relief regulator passes nothing until its inlet is over its set point**, and over its outlet, exactly. Its
flow is never negative. -/
theorem relief_spec {g S W : ℝ} (hg : 0 ≤ g) (hS : 0 < S) (hW : 0 < W) (set pa pb : ℝ) :
    (pa ≤ max set pb → regulatorFlow g S true set W pa pb = 0) ∧ 0 ≤ regulatorFlow g S true set W pa pb ∧
    regulatorFlow g S true set W pa pb ≤ g * max 0 (pa - max set pb) := by
  have d := regDrive_le hW true set pa pb
  simp only [↓reduceIte] at d
  obtain ⟨c0, cnn, cle, _, _⟩ := checkStreams_spec hg hS (regDrive true set W pa pb)
  have e : regulatorFlow g S true set W pa pb = (checkStreams g S (regDrive true set W pa pb)).1 := rfl
  rw [e]
  refine ⟨fun h => c0 (by linarith), cnn, cle.trans ?_⟩
  exact mul_le_mul_of_nonneg_left (max_le_max (le_refl 0) d) hg

/-- `Network.turbineFlow`: a nozzle c (its size x how far it is open) passing gas of density rho from p_a to p_b by
the ellipse law, its difference softened over the band S as a root law's drive. -/
noncomputable def turbineFlow (c rho S pa pb : ℝ) : ℝ :=
  c * Real.sqrt (rho * ((pa + pb) * (S * checkRoot ((pa - pb) / S)) / pa))

/-- **A turbine passes nothing unless its inlet is over its outlet**, exactly; its flow is never negative and never
more than the ellipse law's c sqrt(rho (p_a^2 - p_b^2) / p_a). -/
theorem turbineFlow_spec {c rho S pa pb : ℝ} (hc : 0 ≤ c) (hrho : 0 ≤ rho) (hS : 0 < S) (hpa : 0 < pa) (hpb : 0 ≤ pb) :
    (pa ≤ pb → turbineFlow c rho S pa pb = 0) ∧ 0 ≤ turbineFlow c rho S pa pb ∧
    turbineFlow c rho S pa pb ≤ c * Real.sqrt (rho * ((pa + pb) * max 0 (pa - pb) / pa)) := by
  obtain ⟨r0, rnn, rle⟩ := checkRoot_spec ((pa - pb) / S)
  unfold turbineFlow
  refine ⟨fun h => ?_, mul_nonneg hc (Real.sqrt_nonneg _), ?_⟩
  · rw [r0 (div_nonpos_of_nonpos_of_nonneg (by linarith) hS.le)]
    simp
  · refine mul_le_mul_of_nonneg_left (Real.sqrt_le_sqrt ?_) hc
    refine mul_le_mul_of_nonneg_left ?_ hrho
    refine div_le_div_of_nonneg_right ?_ hpa.le
    refine mul_le_mul_of_nonneg_left ?_ (by linarith)
    have h1 : S * max 0 ((pa - pb) / S) = max 0 (pa - pb) := by
      rw [mul_max_of_nonneg _ _ hS.le, mul_zero]
      congr 1
      field_simp
    rw [← h1]
    exact mul_le_mul_of_nonneg_left rle hS.le

/-- **A gas-only edge** (a vent, a burner's intake) passes its stream times the share of its port above the liquid:
never negative, never more than the stream, and nothing with its port under the liquid. -/
theorem gasOnly_spec {q share : ℝ} (hq : 0 ≤ q) (h0 : 0 ≤ share) (h1 : share ≤ 1) :
    0 ≤ share * q ∧ share * q ≤ q ∧ (share = 0 → share * q = 0) :=
  ⟨mul_nonneg h0 hq, mul_le_of_le_one_left hq h1, fun h => by rw [h, zero_mul]⟩

/-! ### A prescribed flow -/

/-- `Network.flowSigma`: x / (1 + x^4)^(1/4), the share of its rate a FLOW edge passes at x = M / (rate tau). -/
noncomputable def flowSigma (x : ℝ) : ℝ := x / (1 + x ^ 4) ^ ((4 : ℝ)⁻¹)

/-- **sigma is a share**, from 0 to 1, and never more than x itself. -/
theorem flowSigma_spec {x : ℝ} (hx : 0 ≤ x) : 0 ≤ flowSigma x ∧ flowSigma x ≤ 1 ∧ flowSigma x ≤ x := by
  have hb : 0 < 1 + x ^ 4 := by positivity
  have hd : 0 < (1 + x ^ 4) ^ ((4 : ℝ)⁻¹) := Real.rpow_pos_of_pos hb _
  have h1 : 1 ≤ (1 + x ^ 4) ^ ((4 : ℝ)⁻¹) :=
    Real.one_le_rpow (by nlinarith [pow_nonneg hx 4]) (by norm_num)
  have hxd : x ≤ (1 + x ^ 4) ^ ((4 : ℝ)⁻¹) := by
    have e : (x ^ 4) ^ ((4 : ℝ)⁻¹) = x := by
      have := Real.pow_rpow_inv_natCast hx (show (4 : ℕ) ≠ 0 by norm_num)
      simpa using this
    calc x = (x ^ 4) ^ ((4 : ℝ)⁻¹) := e.symm
      _ ≤ (1 + x ^ 4) ^ ((4 : ℝ)⁻¹) :=
        Real.rpow_le_rpow (pow_nonneg hx 4) (by linarith) (by norm_num)
  unfold flowSigma
  exact ⟨div_nonneg hx hd.le, (div_le_one hd).2 hxd, div_le_self hx h1⟩

/-- `Network.flowRate`: a FLOW edge's flow, its rate x sigma of the mass M its draw can take over rate x tau, x a
gate on a's port (minPa) and one on b's (maxPa), each over its band. -/
noncomputable def flowQ (rate tau M W V minPa maxPa pa pb : ℝ) : ℝ :=
  rate * flowSigma (M / (rate * tau)) * checkGate ((pa - minPa) / W) * checkGate ((maxPa - pb) / V)

/-- **A FLOW edge shuts exactly at its gates** (it passes nothing once a's port is at or under minPa, or b's at or
over maxPa); its flow is never negative, never more than its rate, and never more than M / tau: a sink takes a node
dry no faster than its time constant, and from nothing takes nothing. -/
theorem flow_spec {rate tau M W V : ℝ} (hr : 0 ≤ rate) (ht : 0 < tau) (hM : 0 ≤ M) (hW : 0 < W) (hV : 0 < V)
    (minPa maxPa pa pb : ℝ) :
    (pa ≤ minPa → flowQ rate tau M W V minPa maxPa pa pb = 0) ∧
    (maxPa ≤ pb → flowQ rate tau M W V minPa maxPa pa pb = 0) ∧
    0 ≤ flowQ rate tau M W V minPa maxPa pa pb ∧ flowQ rate tau M W V minPa maxPa pa pb ≤ rate ∧
    flowQ rate tau M W V minPa maxPa pa pb ≤ M / tau := by
  obtain ⟨ga0, gann, ga1⟩ := checkGate_spec ((pa - minPa) / W)
  obtain ⟨gb0, gbnn, gb1⟩ := checkGate_spec ((maxPa - pb) / V)
  have hx : 0 ≤ M / (rate * tau) := div_nonneg hM (mul_nonneg hr ht.le)
  obtain ⟨s0, s1, sx⟩ := flowSigma_spec hx
  have hg : 0 ≤ checkGate ((pa - minPa) / W) * checkGate ((maxPa - pb) / V) := mul_nonneg gann gbnn
  have hg1 : checkGate ((pa - minPa) / W) * checkGate ((maxPa - pb) / V) ≤ 1 :=
    (mul_le_mul ga1 gb1 gbnn zero_le_one).trans_eq (mul_one 1)
  have e : flowQ rate tau M W V minPa maxPa pa pb =
      rate * flowSigma (M / (rate * tau)) * (checkGate ((pa - minPa) / W) * checkGate ((maxPa - pb) / V)) := by
    unfold flowQ
    ring
  have hrs : 0 ≤ rate * flowSigma (M / (rate * tau)) := mul_nonneg hr s0
  -- (rate x sigma is at most M / tau: sigma(x) <= x, and rate x M / (rate tau) is M / tau, or 0 at no rate)
  have hm : rate * flowSigma (M / (rate * tau)) ≤ M / tau := by
    rcases hr.eq_or_lt with h | h
    · rw [← h, zero_mul]
      exact div_nonneg hM ht.le
    · calc rate * flowSigma (M / (rate * tau)) ≤ rate * (M / (rate * tau)) := mul_le_mul_of_nonneg_left sx hr
        _ = M / tau := by field_simp
  refine ⟨fun h => ?_, fun h => ?_, ?_, ?_, ?_⟩
  · unfold flowQ
    rw [ga0 (div_nonpos_of_nonpos_of_nonneg (by linarith) hW.le)]
    ring
  · unfold flowQ
    rw [gb0 (div_nonpos_of_nonpos_of_nonneg (by linarith) hV.le)]
    ring
  · rw [e]
    exact mul_nonneg hrs hg
  · rw [e]
    calc rate * flowSigma (M / (rate * tau)) * _ ≤ rate * flowSigma (M / (rate * tau)) * 1 :=
          mul_le_mul_of_nonneg_left hg1 hrs
      _ ≤ rate * 1 := by rw [mul_one]; exact mul_le_mul_of_nonneg_left s1 hr
      _ = rate := mul_one rate
  · rw [e]
    calc rate * flowSigma (M / (rate * tau)) * _ ≤ rate * flowSigma (M / (rate * tau)) * 1 :=
          mul_le_mul_of_nonneg_left hg1 hrs
      _ ≤ M / tau := by rw [mul_one]; exact hm

/-! ### What the streams carry -/

variable {ι : Type} [Fintype ι]

/-- The flow of component k from a to b: q+ of a's draw less q- of b's (`Network.flux`). -/
def carried (qp qm : ℝ) (ca cb : ι → ℝ) (k : ι) : ℝ := qp * ca k - qm * cb k

/-- **Where both ends draw the same, the edge carries the net flow of it**: nothing at rest, and no mixing by the
return stream. -/
theorem carried_same (qp qm : ℝ) (c : ι → ℝ) (k : ι) : carried qp qm c c k = (qp - qm) * c k := by
  unfold carried
  ring

/-- **An end sends only what it draws**: no flow of k from a if a's draw has none. -/
theorem carried_has {qp qm : ℝ} {ca cb : ι → ℝ} {k : ι} (hq : 0 ≤ qm) (hb : 0 ≤ cb k) (ha : ca k = 0) :
    carried qp qm ca cb k ≤ 0 := by
  unfold carried
  rw [ha, mul_zero, zero_sub]
  exact neg_nonpos.2 (mul_nonneg hq hb)

/-- The mass an edge moves: each stream times the sum of the shares it draws. -/
theorem carried_total (qp qm : ℝ) (ca cb : ι → ℝ) :
    ∑ k, carried qp qm ca cb k = qp * ∑ k, ca k - qm * ∑ k, cb k := by
  unfold carried
  rw [sum_sub_distrib, mul_sum, mul_sum]

/-- **The mass moved is the net flow less what the shares leave out.** A gas's shares leave out the air cushion (it
is never drawn), so an edge drawing gas moves a little less than the flow `Edge.flow` reports. -/
theorem carried_total_gap {qp qm : ℝ} {ca cb : ι → ℝ} (hp : 0 ≤ qp) (hm : 0 ≤ qm)
    (ha : ∑ k, ca k ≤ 1) (hb : ∑ k, cb k ≤ 1) :
    |∑ k, carried qp qm ca cb k - (qp - qm)| ≤ qp * (1 - ∑ k, ca k) + qm * (1 - ∑ k, cb k) := by
  rw [carried_total]
  have h1 : 0 ≤ qp * (1 - ∑ k, ca k) := mul_nonneg hp (by linarith)
  have h2 : 0 ≤ qm * (1 - ∑ k, cb k) := mul_nonneg hm (by linarith)
  rw [abs_le]
  constructor <;> nlinarith

theorem carried_total_whole (qp qm : ℝ) {ca cb : ι → ℝ} (ha : ∑ k, ca k = 1) (hb : ∑ k, cb k = 1) :
    ∑ k, carried qp qm ca cb k = qp - qm := by
  rw [carried_total, ha, hb, mul_one, mul_one]

/-! ### Conduction -/

/-- How much of an edge's conductance a node's contents carry: m / (m + c), c the contents at which it is half. -/
noncomputable def wetted (m c : ℝ) : ℝ := m / (m + c)

theorem wetted_bounds {m c : ℝ} (hm : 0 ≤ m) (hc : 0 < c) : 0 ≤ wetted m c ∧ wetted m c < 1 := by
  unfold wetted
  have h : 0 < m + c := by linarith
  exact ⟨div_nonneg hm h.le, (div_lt_one h).2 (by linarith)⟩

/-- Heat from a to b (`Network.conduction`). -/
def conduction (G wa wb Ta Tb : ℝ) : ℝ := G * wa * wb * (Ta - Tb)

/-- **Conducted heat never lowers entropy**: Q (1/Tb - 1/Ta) >= 0, so heat goes from hot to cold. -/
theorem conduction_entropy {G wa wb Ta Tb : ℝ} (hG : 0 ≤ G) (ha : 0 ≤ wa) (hb : 0 ≤ wb) (hTa : 0 < Ta)
    (hTb : 0 < Tb) : 0 ≤ conduction G wa wb Ta Tb * (1 / Tb - 1 / Ta) := by
  have h : conduction G wa wb Ta Tb * (1 / Tb - 1 / Ta) = G * wa * wb * ((Ta - Tb) ^ 2 / (Ta * Tb)) := by
    unfold conduction
    field_simp
  rw [h]
  exact mul_nonneg (mul_nonneg (mul_nonneg hG ha) hb) (div_nonneg (sq_nonneg _) (mul_pos hTa hTb).le)

theorem conduction_rest (G wa wb T : ℝ) : conduction G wa wb T T = 0 := by
  unfold conduction
  ring

/-! ### The exchange through an opening: liquid down, gas up -/

/-- The exchanged volume flow (`Network.exchangeFlux`): none unless the liquid above is the denser. -/
def exchangeQ (X rhoL rhoG grav wl wg : ℝ) : ℝ := X * max 0 (rhoL - rhoG) * grav * wl * wg

theorem exchangeQ_nonneg {X rhoL rhoG grav wl wg : ℝ} (hX : 0 ≤ X) (hgr : 0 ≤ grav) (hl : 0 ≤ wl)
    (hg : 0 ≤ wg) : 0 ≤ exchangeQ X rhoL rhoG grav wl wg := by
  unfold exchangeQ
  exact mul_nonneg (mul_nonneg (mul_nonneg (mul_nonneg hX (le_max_left _ _)) hgr) hl) hg

theorem exchangeQ_pos {X rhoL rhoG grav wl wg : ℝ} (h : exchangeQ X rhoL rhoG grav wl wg ≠ 0) :
    rhoG < rhoL := by
  by_contra hn
  apply h
  unfold exchangeQ
  rw [max_eq_left (by linarith)]
  ring

/-- The flow of component k downwards: Q rhoL of the liquid's shares less Q rhoG of the gas's. -/
def exchanged (Q rhoL rhoG : ℝ) (liq gas : ι → ℝ) (k : ι) : ℝ := Q * rhoL * liq k - Q * rhoG * gas k

theorem exchanged_total (Q rhoL rhoG : ℝ) (liq gas : ι → ℝ) :
    ∑ k, exchanged Q rhoL rhoG liq gas k = Q * rhoL * ∑ k, liq k - Q * rhoG * ∑ k, gas k := by
  unfold exchanged
  rw [sum_sub_distrib, mul_sum, mul_sum]

/-- **The exchange never lifts mass**: with the liquid the denser, the net mass goes down. -/
theorem exchanged_down {Q rhoL rhoG : ℝ} {liq gas : ι → ℝ} (hQ : 0 ≤ Q) (hr : rhoG ≤ rhoL) (hrg : 0 ≤ rhoG)
    (hl : ∑ k, liq k = 1) (hg : ∑ k, gas k ≤ 1) : 0 ≤ ∑ k, exchanged Q rhoL rhoG liq gas k := by
  rw [exchanged_total, hl, mul_one]
  have h1 : Q * rhoG * ∑ k, gas k ≤ Q * rhoG * 1 := mul_le_mul_of_nonneg_left hg (mul_nonneg hQ hrg)
  have h2 : Q * rhoG ≤ Q * rhoL := mul_le_mul_of_nonneg_left hr hQ
  linarith

variable {κ : Type} [Fintype κ]

/-- The density of a mix of layers by shares of its mass w: the volumes add (`MixFluid.rhoLiquid`). -/
noncomputable def rhoMix (w rho : κ → ℝ) : ℝ := 1 / ∑ j, w j / rho j

/-- **The liquid sent down fills the volume Q**, also where the opening sees several layers: layer j's part is
Q rhoMix w_j kg, of volume Q rhoMix w_j / rho_j. -/
theorem exchanged_liquid_volume {w rho : κ → ℝ} (hw : ∀ j, 0 ≤ w j) (hsum : ∑ j, w j = 1)
    (hrho : ∀ j, 0 < rho j) (Q : ℝ) : ∑ j, Q * rhoMix w rho * w j / rho j = Q := by
  have hpos : 0 < ∑ j, w j / rho j := by
    apply sum_pos'
    · intro j _
      exact div_nonneg (hw j) (hrho j).le
    · by_contra hn
      have hz : ∀ j ∈ (univ : Finset κ), w j = 0 := by
        intro j hj
        by_contra hne
        exact hn ⟨j, hj, div_pos (lt_of_le_of_ne (hw j) (Ne.symm hne)) (hrho j)⟩
      rw [sum_eq_zero hz] at hsum
      exact zero_ne_one hsum
  have e : ∀ j, Q * rhoMix w rho * w j / rho j = Q * rhoMix w rho * (w j / rho j) := fun j => by ring
  simp only [e]
  rw [← mul_sum]
  unfold rhoMix
  field_simp

/-- **The gas brought up is the share Q / Vg of the node's real gas**: the cushion c stays, as its share of the
draw is left out. -/
theorem exchanged_gas {mg c Vg : ℝ} (h : mg + c ≠ 0) (Q : ℝ) :
    Q * ((mg + c) / Vg) * (mg / (mg + c)) = Q / Vg * mg := by
  field_simp

/-! ### Windows: what a port draws -/

/-- t^2 (3 - 2 t): 0 at 0, 1 at 1, flat at both. -/
def poly (t : ℝ) : ℝ := t * t * (3 - 2 * t)

/-- `Network.smoothStep`: 0 up to -1, 1 from 1. -/
noncomputable def smoothStep (x : ℝ) : ℝ :=
  if x ≤ -1 then 0 else if 1 ≤ x then 1 else poly (0.5 * (x + 1))

theorem poly_mono {s t : ℝ} (hs : 0 ≤ s) (hst : s ≤ t) (ht : t ≤ 1) : poly s ≤ poly t := by
  unfold poly
  have h1 : 0 ≤ (t - s) := by linarith
  have h2 : 0 ≤ s * (1 - s) := mul_nonneg hs (by linarith)
  have h3 : 0 ≤ t * (1 - t) := mul_nonneg (by linarith) (by linarith)
  have h4 : 0 ≤ s * (1 - t) := mul_nonneg hs (by linarith)
  have h5 : 0 ≤ t * (1 - s) := mul_nonneg (by linarith) (by linarith)
  have key : t * t * (3 - 2 * t) - s * s * (3 - 2 * s) =
      (t - s) * (2 * (s * (1 - s)) + 2 * (t * (1 - t)) + s * (1 - t) + t * (1 - s)) := by ring
  have : 0 ≤ (t - s) * (2 * (s * (1 - s)) + 2 * (t * (1 - t)) + s * (1 - t) + t * (1 - s)) :=
    mul_nonneg h1 (by linarith)
  linarith

/-- The step is the polynomial of its argument held to [0, 1]. -/
theorem smoothStep_eq (x : ℝ) : smoothStep x = poly (max 0 (min 1 (0.5 * (x + 1)))) := by
  unfold smoothStep
  by_cases h1 : x ≤ -1
  · simp only [h1, ↓reduceIte]
    rw [min_eq_right (by linarith), max_eq_left (by linarith)]
    unfold poly
    ring
  · by_cases h2 : 1 ≤ x
    · simp only [h1, h2, ↓reduceIte]
      rw [min_eq_left (by linarith), max_eq_right (by norm_num)]
      unfold poly
      ring
    · simp only [h1, h2, ↓reduceIte]
      rw [min_eq_right (by linarith), max_eq_right (by linarith)]

/-- **A window is a share**: between 0 and 1. -/
theorem smoothStep_bounds (x : ℝ) : 0 ≤ smoothStep x ∧ smoothStep x ≤ 1 := by
  rw [smoothStep_eq]
  have h0 : (0 : ℝ) ≤ max 0 (min 1 (0.5 * (x + 1))) := le_max_left _ _
  have h1 : max 0 (min 1 (0.5 * (x + 1))) ≤ (1 : ℝ) := max_le (by norm_num) (min_le_left _ _)
  have a := poly_mono (le_refl 0) h0 h1
  have b := poly_mono h0 h1 (le_refl 1)
  unfold poly at a b ⊢
  constructor <;> linarith

/-- **A higher surface never draws less liquid.** -/
theorem smoothStep_mono : Monotone smoothStep := by
  intro x y hxy
  rw [smoothStep_eq, smoothStep_eq]
  have h0 : (0 : ℝ) ≤ max 0 (min 1 (0.5 * (x + 1))) := le_max_left _ _
  have h1 : max 0 (min 1 (0.5 * (y + 1))) ≤ (1 : ℝ) := max_le (by norm_num) (min_le_left _ _)
  exact poly_mono h0 (max_le_max (le_refl 0) (min_le_min (le_refl 1) (by linarith))) h1

/-- The window of a port at `f` under a layer whose top is at `top`, with the band `B` (`Math.min(f, 1 - BAND)`). -/
noncomputable def window (B f top : ℝ) : ℝ := smoothStep ((top - min f (1 - B)) * (2 / B) - 1)

theorem window_mono {B : ℝ} (hB : 0 < B) (f : ℝ) {s t : ℝ} (h : s ≤ t) : window B f s ≤ window B f t := by
  unfold window
  apply smoothStep_mono
  have : 0 ≤ 2 / B := (div_pos (by norm_num) hB).le
  nlinarith

/-- **A full node (`top = 1`) has `window = 1` at every port `f ≤ 1`** (thanks to `min f (1 - B)`). -/
theorem window_full {B f : ℝ} (hB : 0 < B) : window B f 1 = 1 := by
  unfold window smoothStep
  have hm : min f (1 - B) ≤ 1 - B := min_le_right _ _
  have h1 : B ≤ 1 - min f (1 - B) := by linarith
  have h2 : (1 : ℝ) ≤ (1 - min f (1 - B)) * (2 / B) - 1 := by
    have hmul : B * (2 / B) = 2 := by field_simp
    have hle : B * (2 / B) ≤ (1 - min f (1 - B)) * (2 / B) :=
      mul_le_mul_of_nonneg_right h1 (div_pos (by norm_num) hB).le
    linarith
  have hnot : ¬ (1 - min f (1 - B)) * (2 / B) - 1 ≤ -1 := by linarith
  simp only [hnot, h2, ↓reduceIte]

/-! ### Pump and turbine shaft work (F9, F10) -/

/--
**F9. Pump shaft power (`Network.pumpWork`)**: for a pump moving mass rate `qMass` of fluid of density `rhoFluid`
(`rhoGas` for a gas pump, NOT `gasDraw = rhoGas * (1 - w)`!) against head `P = S * spc(-drive / S)` at efficiency `eta`.
Not specified here: an anyPhase pump on gas, whose `P` is replaced by the adiabatic work of compression (PumpTest checks it).
-/
noncomputable def pumpWork (qMass rhoFluid eta S drive : ℝ) : ℝ :=
  qMass * (S * spc (-drive / S)) / (rhoFluid * eta)

/-- For a gas pump whose flow scales with the unsubmerged port share `1 - w`, dividing by `rhoGas` (not `gasDraw`)
makes shaft work non-negative, proportional to `1 - w`, and zero when the port is submerged (`w = 1`). -/
theorem pumpWork_gas_spec {qDry rhoGas eta S w drive : ℝ}
    (hq : 0 ≤ qDry) (hrho : 0 < rhoGas) (heta : 0 < eta) (hS : 0 < S) (hw : w ≤ 1) :
    0 ≤ pumpWork (rhoGas * (1 - w) * qDry) rhoGas eta S drive ∧
    pumpWork (rhoGas * (1 - w) * qDry) rhoGas eta S drive =
      (1 - w) * (qDry * (S * spc (-drive / S)) / eta) ∧
    (w = 1 → pumpWork (rhoGas * (1 - w) * qDry) rhoGas eta S drive = 0) := by
  unfold pumpWork
  have hP : 0 < S * spc (-drive / S) := mul_pos hS (spc_pos _)
  have hden : 0 < rhoGas * eta := mul_pos hrho heta
  have heq : rhoGas * (1 - w) * qDry * (S * spc (-drive / S)) / (rhoGas * eta) =
      (1 - w) * (qDry * (S * spc (-drive / S)) / eta) := by
    field_simp [hrho.ne', heta.ne']
  refine ⟨?_, heq, fun h => by rw [heq, h, sub_self, zero_mul]⟩
  rw [heq]
  exact mul_nonneg (sub_nonneg.mpr hw) (div_nonneg (mul_nonneg hq hP.le) heta.le)

/--
**F10. Turbine shaft power (`Network.turbineWork`)**: `eta * drop * q * xw`, where `xw` is species 0's share from
`drawOf(e)` (matching `turbineJacobian` and `flux`).
-/
noncomputable def turbineWork (eta drop q xw : ℝ) : ℝ := eta * drop * q * xw

theorem turbineWork_spec {eta drop c rho S pa pb xw : ℝ}
    (heta : 0 ≤ eta) (hdrop : 0 ≤ drop) (hc : 0 ≤ c) (hrho : 0 ≤ rho) (hS : 0 < S)
    (hpa : 0 < pa) (hpb : 0 ≤ pb) (hxw0 : 0 ≤ xw) (hxw1 : xw ≤ 1) :
    (pa ≤ pb → turbineWork eta drop (turbineFlow c rho S pa pb) xw = 0) ∧
    0 ≤ turbineWork eta drop (turbineFlow c rho S pa pb) xw ∧
    turbineWork eta drop (turbineFlow c rho S pa pb) xw ≤ eta * drop * turbineFlow c rho S pa pb := by
  obtain ⟨h0, hnn, _⟩ := turbineFlow_spec hc hrho hS hpa hpb
  unfold turbineWork
  refine ⟨fun h => by rw [h0 h]; ring, ?_, ?_⟩
  · exact mul_nonneg (mul_nonneg (mul_nonneg heta hdrop) hnn) hxw0
  · exact mul_le_of_le_one_right (mul_nonneg (mul_nonneg heta hdrop) hnn) hxw1

/-- What a port draws of layer k (`MixFluid.drawD`): its window less the window of the layer below; X k is the window
under the top of the k layers from the bottom (X 0 = 0: under the floor, nothing). The gas has the rest. -/
def layerShare (X : ℕ → ℝ) (k : ℕ) : ℝ := X (k + 1) - X k

theorem layerShare_nonneg {X : ℕ → ℝ} (hX : Monotone X) (k : ℕ) : 0 ≤ layerShare X k :=
  sub_nonneg.2 (hX (Nat.le_succ k))

/-- **The layers' shares and the gas's make one whole.** -/
theorem layerShare_total (X : ℕ → ℝ) (h0 : X 0 = 0) (L : ℕ) :
    ∑ k ∈ range L, layerShare X k + (1 - X L) = 1 := by
  unfold layerShare
  rw [sum_range_sub (f := X), h0]
  ring

/-- **A draw's shares sum to 1 less the gas part's cushion**: with each layer's shares summing to 1 and the gas's
to sG, the whole is 1 - (1 - X L) (1 - sG). Never over 1; exactly 1 under liquid. -/
theorem draw_total (X : ℕ → ℝ) (h0 : X 0 = 0) (L : ℕ) (sG : ℝ) :
    ∑ k ∈ range L, layerShare X k * 1 + (1 - X L) * sG = 1 - (1 - X L) * (1 - sG) := by
  have h := layerShare_total X h0 L
  simp only [mul_one]
  linarith

/-! ### Rest -/

/-- The backward Euler residual of a step from Y0 to Y: Y - Y0 - dt F(Y) (`Network.residual`). -/
def residual (F : (ι → ℝ) → ι → ℝ) (Y0 Y : ι → ℝ) (dt : ℝ) (i : ι) : ℝ := Y i - Y0 i - dt * F Y i

/-- **A state at rest stays put, whatever the step's length**: Y0 solves the step from Y0 exactly when every
net flux is zero there. -/
theorem rest_iff (F : (ι → ℝ) → ι → ℝ) (Y0 : ι → ℝ) {dt : ℝ} (hdt : dt ≠ 0) :
    (∀ i, residual F Y0 Y0 dt i = 0) ↔ ∀ i, F Y0 i = 0 := by
  unfold residual
  constructor
  · intro h i
    have := h i
    rw [sub_self, zero_sub, neg_eq_zero] at this
    exact (mul_eq_zero.1 this).resolve_left hdt
  · intro h i
    rw [h i]
    ring

end FluidSpec.Flux
