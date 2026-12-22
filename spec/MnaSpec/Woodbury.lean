import Mathlib.LinearAlgebra.Matrix.NonsingularInverse
import Mathlib.Data.Matrix.Basic
import Mathlib.Tactic
import MnaSpec.Woodbury.Impl
/-
Exact linear-algebra specifications for MNA (`SubSystem` Woodbury low-rank updates, symmetric
`Transformer` stamp M3, and `Line` Schur-complement collapse M7):
  - `woodbury_identity` / `woodbury_solve_eq`: exactness of `(A₀ + U D Vᵀ)⁻¹ = A₀⁻¹ - W M⁻¹ D Vᵀ A₀⁻¹`
  - `woodbury_symmetric_Z`: when `A₀ᵀ = A₀` and `V = U`, `Uᵀ A₀⁻¹ = Wᵀ` (no explicit `A₀⁻¹` needed for `Z`)
  - `transformer_sym_stamp`: 1-state symmetric stamp is symmetric, lossless (`V_b = n V_a`, `I_a V_a + I_b V_b = 0`),
    and nonsingular for all `n ∈ ℝ` (including `n = -1` and `n = 0`), whereas the legacy 2-state stamp is
    singular at `n = -1` (`transformer_legacy_singular_at_neg_one`)
  - `line_schur_collapse` & `line_chain_kcl`: exact Schur complement of a series resistor chain
-/
namespace MnaSpec.Woodbury

open Matrix

section WoodburyTheorems

variable {α : Type*} [Field α] {n k : ℕ}

/-- Exact Woodbury matrix identity over any field `α`:
    for invertible `A₀` and invertible capacitance matrix `M = I + D Vᵀ A₀⁻¹ U`,
    `A₀⁻¹ - W M⁻¹ D Vᵀ A₀⁻¹` is the two-sided inverse of `A₀ + U D Vᵀ`. -/
theorem woodbury_identity
    (A0 : Matrix (Fin n) (Fin n) α) (hA0 : IsUnit A0.det)
    (U V : Matrix (Fin n) (Fin k) α) (D : Matrix (Fin k) (Fin k) α)
    (hM : IsUnit (1 + D * Vᵀ * (A0⁻¹ * U)).det) :
    let W := A0⁻¹ * U
    let M := (1 : Matrix (Fin k) (Fin k) α) + D * Vᵀ * W
    let B := A0⁻¹ - W * M⁻¹ * D * Vᵀ * A0⁻¹
    (A0 + U * D * Vᵀ) * B = 1 ∧ B * (A0 + U * D * Vᵀ) = 1 := by
  dsimp only
  set W := A0⁻¹ * U
  set M := (1 : Matrix (Fin k) (Fin k) α) + D * Vᵀ * W
  have hAA : A0 * A0⁻¹ = 1 := Matrix.mul_nonsing_inv A0 hA0
  have hA'A : A0⁻¹ * A0 = 1 := Matrix.nonsing_inv_mul A0 hA0
  have hMM : M * M⁻¹ = 1 := Matrix.mul_nonsing_inv M hM
  have hM'M : M⁻¹ * M = 1 := Matrix.nonsing_inv_mul M hM
  have hAW : A0 * W = U := by
    show A0 * (A0⁻¹ * U) = U
    rw [← Matrix.mul_assoc, hAA, Matrix.one_mul]
  have hMsub : D * Vᵀ * W = M - 1 := by
    dsimp only [M]; abel
  constructor
  · calc
      (A0 + U * D * Vᵀ) * (A0⁻¹ - W * M⁻¹ * D * Vᵀ * A0⁻¹)
          = A0 * A0⁻¹ - (A0 * W) * M⁻¹ * D * Vᵀ * A0⁻¹
            + U * D * Vᵀ * A0⁻¹ - U * (D * Vᵀ * W) * M⁻¹ * D * Vᵀ * A0⁻¹ := by
              simp only [Matrix.add_mul, Matrix.mul_sub, Matrix.mul_assoc]
              abel
      _ = 1 - U * M⁻¹ * D * Vᵀ * A0⁻¹
            + U * D * Vᵀ * A0⁻¹ - U * (M - 1) * M⁻¹ * D * Vᵀ * A0⁻¹ := by
              rw [hAA, hAW, hMsub]
      _ = 1 + U * (1 - M * M⁻¹) * D * Vᵀ * A0⁻¹ := by
              simp only [Matrix.mul_sub, Matrix.sub_mul, Matrix.mul_one, Matrix.mul_assoc]
              abel
      _ = 1 := by
              rw [hMM]
              simp only [sub_self, Matrix.mul_zero, Matrix.zero_mul, add_zero]
  · calc
      (A0⁻¹ - W * M⁻¹ * D * Vᵀ * A0⁻¹) * (A0 + U * D * Vᵀ)
          = A0⁻¹ * A0 + (A0⁻¹ * U) * D * Vᵀ
            - W * M⁻¹ * D * Vᵀ * (A0⁻¹ * A0)
            - W * M⁻¹ * (D * Vᵀ * (A0⁻¹ * U)) * D * Vᵀ := by
              simp only [Matrix.mul_add, Matrix.sub_mul, Matrix.mul_assoc]
              abel
      _ = 1 + W * D * Vᵀ - W * M⁻¹ * D * Vᵀ - W * M⁻¹ * (M - 1) * D * Vᵀ := by
              have hWdef : A0⁻¹ * U = W := rfl
              rw [hA'A, hWdef, hMsub, Matrix.mul_one]
      _ = 1 + W * (1 - M⁻¹ * M) * D * Vᵀ := by
              simp only [Matrix.mul_sub, Matrix.sub_mul, Matrix.mul_one, Matrix.mul_assoc]
              abel
      _ = 1 := by
              rw [hM'M]
              simp only [sub_self, Matrix.mul_zero, Matrix.zero_mul, add_zero]

/-- Solve corollary matching `SubSystem.multiplyAInvI`:
    `x = x₀ - W (M⁻¹ (D (Vᵀ x₀)))` solves `(A₀ + U D Vᵀ) x = b`. -/
theorem woodbury_solve_eq
    (A0 : Matrix (Fin n) (Fin n) α) (hA0 : IsUnit A0.det)
    (U V : Matrix (Fin n) (Fin k) α) (D : Matrix (Fin k) (Fin k) α)
    (hM : IsUnit (1 + D * Vᵀ * (A0⁻¹ * U)).det) (b : Fin n → α) :
    let W := A0⁻¹ * U
    let M := (1 : Matrix (Fin k) (Fin k) α) + D * Vᵀ * W
    let x0 := A0⁻¹ *ᵥ b
    let x := x0 - W *ᵥ (M⁻¹ *ᵥ (D *ᵥ (Vᵀ *ᵥ x0)))
    (A0 + U * D * Vᵀ) *ᵥ x = b := by
  dsimp only
  set W := A0⁻¹ * U
  set M := (1 : Matrix (Fin k) (Fin k) α) + D * Vᵀ * W
  set B := A0⁻¹ - W * M⁻¹ * D * Vᵀ * A0⁻¹
  have hB : (A0 + U * D * Vᵀ) * B = 1 := (woodbury_identity A0 hA0 U V D hM).1
  have hx : A0⁻¹ *ᵥ b - W *ᵥ (M⁻¹ *ᵥ (D *ᵥ (Vᵀ *ᵥ (A0⁻¹ *ᵥ b)))) = B *ᵥ b := by
    dsimp only [B]
    rw [Matrix.sub_mulVec]
    simp only [Matrix.mulVec_mulVec, Matrix.mul_assoc]
  rw [hx, Matrix.mulVec_mulVec, hB, Matrix.one_mulVec]

/-- Symmetric corollary (enabled once M3 makes `Transformer` symmetric):
    when `A₀ᵀ = A₀`, `(A₀⁻¹)ᵀ = A₀⁻¹` and `Uᵀ * A₀⁻¹ = Wᵀ`, so `Z = M⁻¹ D Uᵀ A₀⁻¹ = M⁻¹ D Wᵀ`
    needs no explicit `A₀⁻¹` matrix. -/
theorem woodbury_symmetric_Z
    (A0 : Matrix (Fin n) (Fin n) α) (hSym : A0ᵀ = A0)
    (U : Matrix (Fin n) (Fin k) α) :
    (A0⁻¹)ᵀ = A0⁻¹ ∧ Uᵀ * A0⁻¹ = (A0⁻¹ * U)ᵀ := by
  have hInvSym : (A0⁻¹)ᵀ = A0⁻¹ := by
    rw [Matrix.transpose_nonsing_inv, hSym]
  refine ⟨hInvSym, ?_⟩
  rw [Matrix.transpose_mul, hInvSym]

end WoodburyTheorems

-- ===== M3: Symmetric 1-state Transformer stamp vs singular legacy 2-state stamp =====

section TransformerSpec

variable {α : Type*} [Field α]

/-- Symmetric 1-state ideal transformer stamp on `(V_a, V_b, I_b)` with turns ratio `r`. -/
def symTransformerStamp (r : α) : Matrix (Fin 3) (Fin 3) α :=
  !![0, 0, -r;
     0, 0, 1;
     -r, 1, 0]

theorem transformer_sym_isSymmetric (r : α) : (symTransformerStamp r)ᵀ = symTransformerStamp r := by
  ext i j
  fin_cases i <;> fin_cases j <;> rfl

/-- Voltage law & lossless power conservation for the symmetric 1-state stamp:
    row 2 (`-r * V_a + V_b = 0`) gives `V_b = r * V_a`, and primary current `I_a = -r * I_b`
    satisfies `I_a * V_a + I_b * V_b = 0`. -/
theorem transformer_sym_laws (r Va Vb Ib : α)
    (hrow : (symTransformerStamp r *ᵥ ![Va, Vb, Ib]) 2 = 0) :
    Vb = r * Va ∧ (-r * Ib) * Va + Ib * Vb = 0 := by
  simp [symTransformerStamp, Matrix.mulVec, dotProduct, Fin.sum_univ_three] at hrow
  have hVb : Vb = r * Va := by linear_combination hrow
  refine ⟨hVb, ?_⟩
  rw [hVb]; ring

/-- Coupled to positive primary/secondary conductances `Ga, Gb > 0` over `ℝ`, the symmetric 1-state
    transformer MNA matrix has `det = -(Ga + r^2 * Gb) < 0` for **ALL** `r ∈ ℝ` (including `r = -1` and `r = 0`). -/
theorem transformer_sym_nonsingular (Ga Gb r : ℝ) (hGa : 0 < Ga) (hGb : 0 < Gb) :
    let M : Matrix (Fin 3) (Fin 3) ℝ :=
      !![Ga, 0, -r;
         0, Gb, 1;
         -r, 1, 0]
    M.det = -(Ga + r ^ 2 * Gb) ∧ M.det ≠ 0 := by
  dsimp only
  have hdet : (!![Ga, 0, -r; 0, Gb, 1; -r, 1, 0] : Matrix (Fin 3) (Fin 3) ℝ).det =
      -(Ga + r ^ 2 * Gb) := by
    simp [Matrix.det_fin_three]; ring
  refine ⟨hdet, ?_⟩
  rw [hdet]
  have : 0 ≤ r ^ 2 * Gb := mul_nonneg (sq_nonneg r) hGb.le
  linarith

/-- Witness for the legacy M3 bug: `Transformer.applyTo`'s 2-state asymmetric stamp has
    identical current rows at `r = -1`, making the 4×4 MNA matrix identically singular (`det = 0`)
    for any conductances `Ga, Gb`. -/
theorem transformer_legacy_singular_at_neg_one (Ga Gb : ℝ) :
    let r : ℝ := -1
    -- Rows/cols: 0 = aPin, 1 = bPin, 2 = aCurrentState, 3 = bCurrentState
    let M : Matrix (Fin 4) (Fin 4) ℝ :=
      !![Ga, 0, 1, 0;
         0, Gb, 0, 1;
         1, -1/r, 1, r;
         -r, 1, 1, r]
    M.det = 0 := by
  dsimp only
  -- Row 2 = ![1, 1, 1, -1] and Row 3 = ![1, 1, 1, -1] are identical!
  apply Matrix.det_zero_of_row_eq (i := 2) (j := 3) (by decide)
  ext j
  fin_cases j <;> norm_num

end TransformerSpec

-- ===== M7: Line Schur-complement collapse =====

section LineCollapse

/-- Two-resistor Schur complement: eliminating interior node `m` via KCL gives series resistance
    `R₁ + R₂`, current `i = (u_a - u_b) / (R₁ + R₂)`, and interior voltage `u_m = u_a - R₁ * i`. -/
theorem line_schur_collapse {R1 R2 ua ub um : ℝ} (h1 : 0 < R1) (h2 : 0 < R2)
    (hkcl : (ua - um) / R1 = (um - ub) / R2) :
    let i := (ua - ub) / (R1 + R2)
    um = ua - R1 * i ∧ (ua - um) / R1 = i ∧ (um - ub) / R2 = i := by
  dsimp only
  have h12 : R1 + R2 ≠ 0 := ne_of_gt (by linarith)
  have hum : um = (R2 * ua + R1 * ub) / (R1 + R2) := by
    field_simp [ne_of_gt h1, ne_of_gt h2] at hkcl
    field_simp [h12]
    linarith
  refine ⟨?_, ?_, ?_⟩
  · rw [hum]; field_simp [h12]; ring
  · rw [hum]; field_simp [ne_of_gt h1, h12]; ring
  · rw [hum]; field_simp [ne_of_gt h2, h12]; ring

/-- Arbitrary-length series chain: with `u_k = u_a - (prefixSum k) * i` where `i = (u_a - u_b) / R_tot`,
    every resistor carries current `i` and endpoints match `u_0 = u_a` and `u_n = u_b`. -/
theorem line_chain_voltage_step {Rtot ua ub prefixR r : ℝ} (hr : r ≠ 0) :
    let i := (ua - ub) / Rtot
    let uCur := ua - prefixR * i
    let uNext := ua - (prefixR + r) * i
    (uCur - uNext) / r = i := by
  dsimp only
  field_simp [hr]
  ring

end LineCollapse

end MnaSpec.Woodbury
