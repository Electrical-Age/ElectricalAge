import Mathlib.Analysis.SpecialFunctions.ExpDeriv
import Mathlib.Analysis.SpecialFunctions.Log.Basic
import Mathlib.Tactic
import FluidSpec.MonotoneRoot
import MnaSpec.PortLaws.Impl
/-
Exact real-arithmetic specifications for MNA nonlinear port laws:
  - M1 (`getTh_probe_invariant`): affine Thevenin recovery is independent of probe voltage
  - M4 (`powerSource_spec`, `naive_powerSource_zero_bug`): zero-power float vs reverse-bus bug
  - M5 (`buck_forward_flow_iff`, `buck_power_balance`, `buck_u_strictAnti`, `buck_limitRatio_spec`,
        `buck_powerRatio_spec`): buck converter monotonicity (including `bU < 0`!), power balance, roots
  - M6 (`droop_spec`, `droop_bracket`, `droop_cancel_free`, `droop_zero_r`): droop quadratic
  - `PvCurve` (`pvCurve_unique_root`): unique operating point via `FluidSpec.MonotoneRoot`
-/
namespace MnaSpec.PortLaws

-- ===== M1: Probe-voltage invariance of affine Thevenin recovery =====

theorem getTh_probe_invariant {uTh rTh u1 u2 : ℝ} (hR : rTh ≠ 0) :
    u1 + rTh * ((uTh - u1) / rTh) = uTh ∧ u2 + rTh * ((uTh - u2) / rTh) = uTh := by
  constructor <;> field_simp [hR] <;> ring

-- ===== M6: DroopLaw exact quadratic, bracket, cancellation-free form, R → 0 =====

noncomputable def droopU (uTh rTh e k : ℝ) : ℝ :=
  ((uTh - k * rTh) + Real.sqrt ((k * rTh - uTh) ^ 2 + 4 * k * e * rTh)) / 2

theorem droop_disc_nonneg {uTh rTh e k : ℝ} (hR : 0 ≤ rTh) (hE : 0 ≤ e) (hK : 0 ≤ k) :
    0 ≤ (k * rTh - uTh) ^ 2 + 4 * k * e * rTh := by
  have h1 : 0 ≤ (k * rTh - uTh) ^ 2 := sq_nonneg _
  have h2 : 0 ≤ 4 * k * e * rTh := by positivity
  linarith

theorem droop_nonneg {uTh rTh e k : ℝ} (hR : 0 ≤ rTh) (hE : 0 ≤ e) (hK : 0 ≤ k) :
    0 ≤ droopU uTh rTh e k := by
  unfold droopU
  have hsq : (k * rTh - uTh) ^ 2 ≤ (k * rTh - uTh) ^ 2 + 4 * k * e * rTh := by
    have : 0 ≤ 4 * k * e * rTh := by positivity
    linarith
  have habs : |k * rTh - uTh| ≤ Real.sqrt ((k * rTh - uTh) ^ 2 + 4 * k * e * rTh) := by
    rw [← Real.sqrt_sq_eq_abs]
    exact Real.sqrt_le_sqrt hsq
  have hle : k * rTh - uTh ≤ Real.sqrt ((k * rTh - uTh) ^ 2 + 4 * k * e * rTh) :=
    le_trans (le_abs_self _) habs
  linarith

/-- Exact droop law: `U * (U - uTh) / R = k * (E - U)` for `R > 0`. -/
theorem droop_spec {uTh rTh e k : ℝ} (hR : 0 < rTh) (hE : 0 ≤ e) (hK : 0 ≤ k) :
    let u := droopU uTh rTh e k
    u * (u - uTh) / rTh = k * (e - u) := by
  dsimp only
  set s := Real.sqrt ((k * rTh - uTh) ^ 2 + 4 * k * e * rTh)
  have hs : s ^ 2 = (k * rTh - uTh) ^ 2 + 4 * k * e * rTh :=
    Real.sq_sqrt (droop_disc_nonneg hR.le hE hK)
  have hu : droopU uTh rTh e k = ((uTh - k * rTh) + s) / 2 := rfl
  rw [hu]
  field_simp [ne_of_gt hR]
  nlinarith [hs]

/-- Cancellation-free identity when `b = k*R - uTh > 0`. -/
theorem droop_cancel_free {uTh rTh e k : ℝ} (hR : 0 ≤ rTh) (hE : 0 ≤ e) (hK : 0 ≤ k)
    (hb : 0 < k * rTh - uTh) :
    droopU uTh rTh e k =
      (2 * k * e * rTh) / ((k * rTh - uTh) + Real.sqrt ((k * rTh - uTh) ^ 2 + 4 * k * e * rTh)) := by
  unfold droopU
  set b := k * rTh - uTh
  set s := Real.sqrt (b ^ 2 + 4 * k * e * rTh)
  have hs : s ^ 2 = b ^ 2 + 4 * k * e * rTh := Real.sq_sqrt (droop_disc_nonneg hR hE hK)
  have hs0 : 0 ≤ s := Real.sqrt_nonneg _
  have hden : b + s ≠ 0 := ne_of_gt (by linarith)
  rw [eq_div_iff hden]
  have : uTh - k * rTh = -b := by ring
  rw [this]
  nlinarith [hs]

/-- Zero-impedance limit (`R = 0`): stiff voltage bus forces terminal to `uTh` (for `uTh ≥ 0`). -/
theorem droop_zero_r {uTh e k : ℝ} (hu : 0 ≤ uTh) : droopU uTh 0 e k = uTh := by
  unfold droopU
  simp only [mul_zero, sub_zero, zero_sub, add_zero, neg_sq]
  rw [Real.sqrt_sq hu]
  ring

/-- Bracket: for `uTh ≥ 0, k > 0, R > 0, E ≥ 0`, `droopU` lies between `E` and `uTh` (both generating & motoring). -/
theorem droop_bracket {uTh rTh e k : ℝ} (hR : 0 < rTh) (hE : 0 ≤ e) (hK : 0 < k) (huTh : 0 ≤ uTh) :
    min e uTh ≤ droopU uTh rTh e k ∧ droopU uTh rTh e k ≤ max e uTh := by
  set u := droopU uTh rTh e k
  have hu0 : 0 ≤ u := droop_nonneg hR.le hE hK.le
  have heq : u * (u - uTh) = k * rTh * (e - u) := by
    have h := droop_spec (uTh := uTh) hR hE hK.le
    have hR0 : rTh ≠ 0 := ne_of_gt hR
    field_simp [hR0] at h
    linarith
  have hkR : 0 < k * rTh := mul_pos hK hR
  constructor
  · by_contra hlt
    push Not at hlt
    have h1 : u < e := lt_of_lt_of_le hlt (min_le_left _ _)
    have h2 : u < uTh := lt_of_lt_of_le hlt (min_le_right _ _)
    have hlhs : u * (u - uTh) ≤ 0 := mul_nonpos_of_nonneg_of_nonpos hu0 (by linarith)
    have hrhs : 0 < k * rTh * (e - u) := mul_pos hkR (by linarith)
    linarith
  · by_contra hgt
    push Not at hgt
    have h1 : e < u := lt_of_le_of_lt (le_max_left _ _) hgt
    have h2 : uTh < u := lt_of_le_of_lt (le_max_right _ _) hgt
    have huPos : 0 < u := lt_of_le_of_lt huTh h2
    have hlhs : 0 < u * (u - uTh) := mul_pos huPos (by linarith)
    have hrhs : k * rTh * (e - u) < 0 := mul_neg_of_pos_of_neg hkR (by linarith)
    linarith

-- ===== M4: PowerSource / PowerSourceBipole =====

/-- Live M4 bug witness: at `P = 0` and `uTh < 0`, the naive `(√(uTh²) + uTh)/2` formula gives `0`,
    which is strictly above `uTh` and injects positive current `-uTh / R > 0` into a negative bus. -/
theorem naive_powerSource_zero_bug {uTh rTh : ℝ} (hu : uTh < 0) (hR : 0 < rTh) :
    (Real.sqrt (uTh ^ 2) + uTh) / 2 = 0 ∧ (0 - uTh) / rTh > 0 := by
  constructor
  · rw [Real.sqrt_sq_eq_abs, abs_of_neg hu]; ring
  · exact div_pos (by linarith) hR

/-- Positive-power root: satisfies `U * (U - uTh) / R = P`, `U > max 0 uTh`, and equals the
    cancellation-free form when `uTh < 0`. -/
theorem powerSource_pos_spec {uTh rTh p : ℝ} (hR : 0 < rTh) (hP : 0 < p) :
    let s := Real.sqrt (uTh ^ 2 + 4 * p * rTh)
    let u := (uTh + s) / 2
    u * (u - uTh) / rTh = p ∧ 0 < u ∧ uTh < u := by
  dsimp only
  set s := Real.sqrt (uTh ^ 2 + 4 * p * rTh)
  have hdisc : 0 < uTh ^ 2 + 4 * p * rTh := by nlinarith [sq_nonneg uTh, mul_pos hP hR]
  have hs : s ^ 2 = uTh ^ 2 + 4 * p * rTh := Real.sq_sqrt hdisc.le
  have hsGtAbs : |uTh| < s := by
    rw [← Real.sqrt_sq_eq_abs]
    exact Real.sqrt_lt_sqrt (sq_nonneg _) (by nlinarith [mul_pos hP hR])
  refine ⟨?_, ?_, ?_⟩
  · field_simp [ne_of_gt hR]; nlinarith [hs]
  · have := neg_le_abs uTh; linarith
  · have := le_abs_self uTh; linarith

theorem powerSource_cancel_free {uTh rTh p : ℝ} (hR : 0 < rTh) (hP : 0 < p) (hu : uTh < 0) :
    (uTh + Real.sqrt (uTh ^ 2 + 4 * p * rTh)) / 2 =
      (2 * p * rTh) / (-uTh + Real.sqrt (uTh ^ 2 + 4 * p * rTh)) := by
  set s := Real.sqrt (uTh ^ 2 + 4 * p * rTh)
  have hs : s ^ 2 = uTh ^ 2 + 4 * p * rTh := Real.sq_sqrt (by nlinarith [sq_nonneg uTh, mul_pos hP hR])
  have hs0 : 0 ≤ s := Real.sqrt_nonneg _
  have hden : -uTh + s ≠ 0 := ne_of_gt (by linarith)
  rw [eq_div_iff hden]
  nlinarith [hs]

-- ===== M5: BuckConverterProcess =====

/-- Input voltage `u(n)` of the lossy buck converter coupled to `(aU, aR)` and `(bU, bR)`. -/
noncomputable def buckU (aU aR bU bR eta n : ℝ) : ℝ :=
  (n * aR * bU + eta * bR * aU) / (n ^ 2 * aR + eta * bR)

theorem buck_denom_pos {aR bR eta n : ℝ} (haR : 0 < aR) (hbR : 0 < bR) (heta : 0 < eta) :
    0 < n ^ 2 * aR + eta * bR := by
  have h1 : 0 ≤ n ^ 2 * aR := mul_nonneg (sq_nonneg n) haR.le
  have h2 : 0 < eta * bR := mul_pos heta hbR
  linarith

/-- Forward flow on BOTH sides (`iIn > 0` and `iOut > 0`) is equivalent to `n * aU > bU`. -/
theorem buck_forward_flow_iff {aU aR bU bR eta n : ℝ}
    (haR : 0 < aR) (hbR : 0 < bR) (heta : 0 < eta) (hn : 0 < n) :
    let u := buckU aU aR bU bR eta n
    ((aU - u) / aR > 0 ↔ n * aU > bU) ∧ ((n * u - bU) / bR > 0 ↔ n * aU > bU) := by
  dsimp only [buckU]
  set D := n ^ 2 * aR + eta * bR
  have hD : 0 < D := buck_denom_pos haR hbR heta
  have h1 : (aU - (n * aR * bU + eta * bR * aU) / D) / aR = n * (n * aU - bU) / D := by
    field_simp [ne_of_gt haR, ne_of_gt hD]; ring
  have h2 : (n * ((n * aR * bU + eta * bR * aU) / D) - bU) / bR = eta * (n * aU - bU) / D := by
    field_simp [ne_of_gt hbR, ne_of_gt hD]; ring
  rw [h1, h2]
  constructor
  · constructor
    · intro h
      have hp : 0 < n * (n * aU - bU) := (div_pos_iff_of_pos_right hD).mp h
      nlinarith
    · intro h; exact div_pos (mul_pos hn (by linarith)) hD
  · constructor
    · intro h
      have hp : 0 < eta * (n * aU - bU) := (div_pos_iff_of_pos_right hD).mp h
      nlinarith
    · intro h; exact div_pos (mul_pos heta (by linarith)) hD

/-- Exact power balance: `P_out = eta * P_in` for all `n ≠ 0`. -/
theorem buck_power_balance {aU aR bU bR eta n : ℝ}
    (haR : 0 < aR) (hbR : 0 < bR) (heta : 0 < eta) :
    let u := buckU aU aR bU bR eta n
    let v := n * u
    v * ((v - bU) / bR) = eta * (u * ((aU - u) / aR)) := by
  dsimp only [buckU]
  set D := n ^ 2 * aR + eta * bR
  have hD : D ≠ 0 := ne_of_gt (buck_denom_pos haR hbR heta)
  field_simp [ne_of_gt haR, ne_of_gt hbR, hD]
  ring

/-- Monotonicity of `u(n)`: for `0 < n₁ < n₂`, forward flow at `n₁` (`n₁ * aU > bU`) and `u(n₂) > 0`
    (or `u(n₁) > 0`), `u(n₂) < u(n₁)` — holds for **ALL `bU ∈ ℝ` (including `bU < 0`!)**. -/
theorem buck_u_strictAnti {aU aR bU bR eta n1 n2 : ℝ}
    (haU : 0 < aU) (haR : 0 < aR) (hbR : 0 < bR) (heta : 0 < eta)
    (hn1 : 0 < n1) (h12 : n1 < n2) (hfwd : n1 * aU > bU)
    (hu2 : 0 < buckU aU aR bU bR eta n2) :
    buckU aU aR bU bR eta n2 < buckU aU aR bU bR eta n1 := by
  unfold buckU at hu2 ⊢
  set D1 := n1 ^ 2 * aR + eta * bR
  set D2 := n2 ^ 2 * aR + eta * bR
  have hD1 : 0 < D1 := buck_denom_pos haR hbR heta
  have hD2 : 0 < D2 := buck_denom_pos haR hbR heta
  have hnum2 : 0 < n2 * aR * bU + eta * bR * aU := by
    have := (div_pos_iff_of_pos_right hD2).mp hu2; exact this
  rw [div_lt_div_iff₀ hD2 hD1]
  -- Algebraic identity:
  -- (n1 aR bU + eta bR aU)*D2 - (n2 aR bU + eta bR aU)*D1
  -- = aR * (n2 - n1) * (n1 * (n2 aR bU + eta bR aU) + eta bR (n2 aU - bU))
  have hdiff :
      (n1 * aR * bU + eta * bR * aU) * D2 - (n2 * aR * bU + eta * bR * aU) * D1 =
      aR * (n2 - n1) * (n1 * (n2 * aR * bU + eta * bR * aU) + eta * bR * (n2 * aU - bU)) := by
    dsimp only [D1, D2]; ring
  have hfwd2 : 0 < n2 * aU - bU := by nlinarith
  have hpos : 0 < aR * (n2 - n1) * (n1 * (n2 * aR * bU + eta * bR * aU) + eta * bR * (n2 * aU - bU)) := by
    have t1 : 0 < aR * (n2 - n1) := mul_pos haR (by linarith)
    have t2 : 0 < n1 * (n2 * aR * bU + eta * bR * aU) := mul_pos hn1 hnum2
    have t3 : 0 < eta * bR * (n2 * aU - bU) := mul_pos (mul_pos heta hbR) hfwd2
    nlinarith
  linarith

/-- `limitRatio` quadratic equivalence: `n * buckU(n) = vMax` iff `aR*(vMax - bU)*n^2 - eta*bR*aU*n + vMax*eta*bR = 0`. -/
theorem buck_limitRatio_iff {aU aR bU bR eta vMax n : ℝ}
    (haR : 0 < aR) (hbR : 0 < bR) (heta : 0 < eta) :
    n * buckU aU aR bU bR eta n = vMax ↔
      aR * (vMax - bU) * n ^ 2 - eta * bR * aU * n + vMax * eta * bR = 0 := by
  unfold buckU
  set D := n ^ 2 * aR + eta * bR
  have hD : D ≠ 0 := ne_of_gt (buck_denom_pos haR hbR heta)
  constructor
  · intro h
    have h' : n * (n * aR * bU + eta * bR * aU) = vMax * D := by
      have := congrArg (· * D) h
      field_simp [hD] at this
      linarith
    dsimp only [D] at h'
    linarith
  · intro h
    field_simp [hD]
    dsimp only [D] at *
    linarith

/-- `powerRatio` quadratic equivalence: `buckU(n) = u` iff `aR*u*n^2 - aR*bU*n + eta*bR*(u - aU) = 0`. -/
theorem buck_powerRatio_iff {aU aR bU bR eta u n : ℝ}
    (haR : 0 < aR) (hbR : 0 < bR) (heta : 0 < eta) :
    buckU aU aR bU bR eta n = u ↔
      aR * u * n ^ 2 - aR * bU * n + eta * bR * (u - aU) = 0 := by
  unfold buckU
  set D := n ^ 2 * aR + eta * bR
  have hD : D ≠ 0 := ne_of_gt (buck_denom_pos haR hbR heta)
  constructor
  · intro h
    have h' : n * aR * bU + eta * bR * aU = u * D := (div_eq_iff hD).mp h
    dsimp only [D] at h'
    linarith
  · intro h
    rw [div_eq_iff hD]
    dsimp only [D]
    linarith

-- ===== PvCurve: unique operating point via FluidSpec.MonotoneRoot =====

noncomputable def pvCurrent (iph i0 a rByp u : ℝ) : ℝ :=
  if u < 0 then iph - u / rByp else iph - i0 * (Real.exp (u / a) - 1)

noncomputable def pvRes (iph i0 a rByp uTh rTh u : ℝ) : ℝ :=
  (u - uTh) / rTh - pvCurrent iph i0 a rByp u

theorem pvCurrent_continuous {iph i0 a rByp : ℝ} :
    Continuous (pvCurrent iph i0 a rByp) := by
  have heq : pvCurrent iph i0 a rByp = fun u =>
      if 0 ≤ u then iph - i0 * (Real.exp (u / a) - 1) else iph - u / rByp := by
    ext u
    unfold pvCurrent
    split_ifs with h1 h2 h2
    · linarith
    · rfl
    · rfl
    · linarith
  rw [heq]
  apply Continuous.if_le (by fun_prop) (by fun_prop) continuous_const continuous_id
  intro u hu
  have hu0 : u = 0 := hu.symm
  simp [hu0]

theorem pvCurrent_strictAnti {iph i0 a rByp : ℝ} (hi0 : 0 < i0) (ha : 0 < a) (hrB : 0 < rByp) :
    StrictAnti (pvCurrent iph i0 a rByp) := by
  intro x y hxy
  unfold pvCurrent
  split_ifs with hy hx hx
  · have : x / rByp < y / rByp := div_lt_div_of_pos_right hxy hrB
    linarith
  · linarith
  · push Not at hy
    have h1 : 0 < -(x / rByp) := by
      have : x / rByp < 0 := div_neg_of_neg_of_pos hx hrB
      linarith
    have h2 : 0 ≤ i0 * (Real.exp (y / a) - 1) := by
      have : 1 ≤ Real.exp (y / a) := Real.one_le_exp (div_nonneg hy ha.le)
      nlinarith
    linarith
  · push Not at hx hy
    have hexp : Real.exp (x / a) < Real.exp (y / a) :=
      Real.exp_lt_exp.mpr (div_lt_div_of_pos_right hxy ha)
    nlinarith

theorem pvRes_continuous {iph i0 a rByp uTh rTh : ℝ} :
    Continuous (pvRes iph i0 a rByp uTh rTh) := by
  unfold pvRes
  exact ((continuous_id.sub continuous_const).div_const rTh).sub pvCurrent_continuous

theorem pvRes_strictMono {iph i0 a rByp uTh rTh : ℝ}
    (hi0 : 0 < i0) (ha : 0 < a) (hrB : 0 < rByp) (hrTh : 0 < rTh) :
    StrictMono (pvRes iph i0 a rByp uTh rTh) := by
  intro x y hxy
  unfold pvRes
  have h1 : (x - uTh) / rTh < (y - uTh) / rTh := div_lt_div_of_pos_right (by linarith) hrTh
  have h2 : pvCurrent iph i0 a rByp y < pvCurrent iph i0 a rByp x :=
    pvCurrent_strictAnti hi0 ha hrB hxy
  linarith

/-- Existence and uniqueness of `PvCurve.solve` on `[lo, voc]` for any `uTh ≤ voc`, `rTh > 0`,
    reusing `FluidSpec.MonotoneRoot.existsUnique_root`. -/
theorem pvCurve_unique_root {iph i0 a rByp uTh rTh : ℝ}
    (hiph : 0 ≤ iph) (hi0 : 0 < i0) (ha : 0 < a) (hrB : 0 < rByp) (hrTh : 0 < rTh)
    (hVoc : uTh ≤ a * Real.log (1 + iph / i0)) :
    let voc := a * Real.log (1 + iph / i0)
    let lo := min 0 (uTh - rTh * iph)
    lo ≤ voc ∧ ∃! u, u ∈ Set.Icc lo voc ∧ pvRes iph i0 a rByp uTh rTh u = 0 := by
  set voc := a * Real.log (1 + iph / i0)
  set lo := min 0 (uTh - rTh * iph)
  have hvoc0 : 0 ≤ voc := by
    have harg : 1 ≤ 1 + iph / i0 := by
      have : 0 ≤ iph / i0 := div_nonneg hiph hi0.le
      linarith
    exact mul_nonneg ha.le (Real.log_nonneg harg)
  have hlo_le_0 : lo ≤ 0 := min_le_left _ _
  have hlo_le_voc : lo ≤ voc := le_trans hlo_le_0 hvoc0
  have hflo : pvRes iph i0 a rByp uTh rTh lo ≤ 0 := by
    unfold pvRes pvCurrent
    have hterm : (lo - uTh) / rTh - iph ≤ 0 := by
      have hlo2 : lo ≤ uTh - rTh * iph := min_le_right _ _
      have : lo - uTh ≤ -(rTh * iph) := by linarith
      have hdiv : (lo - uTh) / rTh ≤ -(rTh * iph) / rTh := div_le_div_of_nonneg_right this hrTh.le
      have hsimp : -(rTh * iph) / rTh = -iph := by field_simp [ne_of_gt hrTh]
      linarith
    split_ifs with hlt
    · have : lo / rByp ≤ 0 := div_nonpos_of_nonpos_of_nonneg hlo_le_0 hrB.le
      linarith
    · push Not at hlt
      have hlo0 : lo = 0 := le_antisymm hlo_le_0 hlt
      rw [hlo0] at hterm ⊢
      simp only [zero_div, Real.exp_zero, sub_self, mul_zero, sub_zero]
      exact hterm
  have hfhi : 0 ≤ pvRes iph i0 a rByp uTh rTh voc := by
    unfold pvRes pvCurrent
    have h1 : 0 ≤ (voc - uTh) / rTh := div_nonneg (by linarith) hrTh.le
    split_ifs with hlt
    · linarith
    · have hexp : Real.exp (voc / a) = 1 + iph / i0 := by
        have hdiv : voc / a = Real.log (1 + iph / i0) := by
          dsimp only [voc]; field_simp [ne_of_gt ha]
        rw [hdiv, Real.exp_log (by positivity)]
      have hcurr : iph - i0 * (Real.exp (voc / a) - 1) = 0 := by
        rw [hexp]; field_simp [ne_of_gt hi0]; ring
      linarith
  exact ⟨hlo_le_voc,
    FluidSpec.MonotoneRoot.exists_unique_up hlo_le_voc
      pvRes_continuous.continuousOn ((pvRes_strictMono hi0 ha hrB hrTh).strictMonoOn _) hflo hfhi⟩

end MnaSpec.PortLaws
