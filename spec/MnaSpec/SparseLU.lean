import Mathlib.LinearAlgebra.Matrix.NonsingularInverse
import Mathlib.LinearAlgebra.Matrix.Block
import Mathlib.LinearAlgebra.Matrix.ToLinearEquiv
import Mathlib.Data.Matrix.Basic
import Mathlib.Tactic
import MnaSpec.SparseLU.Impl
/-
M9: the sparse factors (`SparseFactors`), in exact arithmetic. `P A Q = L U` with `L` unit lower and `U` upper
triangular, whatever order the pivots were taken in (`rowOf`, `colOf` are any permutations):
  - `forward_solves` (`_unit`), `backward_solves`: the substitutions solve the triangles, `L` and `U` or `Uᵀ` and `Lᵀ`
  - `solve_correct`, `solveTransposed_correct`: with them, `solve` gives `A x = b`, `solveTransposed` `xᵀ A = bᵀ`
  - `solveTransposed_row`: from `e_p`, that is row `p` of the inverse (no symmetry of `A` asked)
  - `regular_iff_pivots`: `A` is regular exactly when no pivot is zero, so `null` is the right answer to a zero one
  - `growth_step`: a pivot of at least `t` times its row's entries lets no entry grow by more than `1 + 1/t` per step
  - `floating_singular`, `floating_shift`: a matrix with `A v = 0`, `v ≠ 0`, is singular, and `v` can be added to any
    solution. In a circuit with no path to ground `v` is every node raised alike (by reading the stamps, not proven)
By reading only, too: that the loops of `Impl.solve` and `solveTransposed` compute the `y`, `z` and `x` assumed here.
Rounding is not covered: that the computed factors are near `P A Q` is checked on recorded ones (`speccheck`, `sparselu`).
-/
namespace MnaSpec.SparseLU

open Matrix Finset

variable {α : Type*} [Field α] {n : ℕ}

/-- `y k = (b k - ∑ j < k, L k j * y j) * (L k k)⁻¹` solves `L y = b`, `L` lower triangular with no zero on its diagonal
    (`Uᵀ`, for the transposed solve; `L` itself with ones there, `forward_solves_unit`). -/
theorem forward_solves (L : Matrix (Fin n) (Fin n) α) (b y : Fin n → α)
    (hdiag : ∀ k, L k k ≠ 0) (hlow : ∀ k j, k < j → L k j = 0)
    (hy : ∀ k, y k = (b k - ∑ j ∈ univ.filter (· < k), L k j * y j) * (L k k)⁻¹) : L *ᵥ y = b := by
  funext k
  have hsplit : ∑ j, L k j * y j = L k k * y k + ∑ j ∈ univ.filter (· < k), L k j * y j := by
    rw [← Finset.sum_filter_add_sum_filter_not univ (· < k), add_comm]
    congr 1
    rw [Finset.sum_eq_single k]
    · intro j hj hjk
      have : k < j := lt_of_le_of_ne (not_lt.mp (Finset.mem_filter.mp hj).2) (Ne.symm hjk)
      rw [hlow k j this, zero_mul]
    · intro h
      exact absurd (Finset.mem_filter.mpr ⟨mem_univ k, lt_irrefl k⟩) h
  show ∑ j, L k j * y j = b k
  rw [hsplit]
  have hk : L k k * y k = b k - ∑ j ∈ univ.filter (· < k), L k j * y j := by
    rw [hy k, mul_comm, mul_assoc, inv_mul_cancel₀ (hdiag k), mul_one]
  rw [hk]
  ring

/-- `forward_solves` with ones on the diagonal: no division. -/
theorem forward_solves_unit (L : Matrix (Fin n) (Fin n) α) (b y : Fin n → α)
    (hdiag : ∀ k, L k k = 1) (hlow : ∀ k j, k < j → L k j = 0)
    (hy : ∀ k, y k = b k - ∑ j ∈ univ.filter (· < k), L k j * y j) : L *ᵥ y = b :=
  forward_solves L b y (fun k => by rw [hdiag]; exact one_ne_zero) hlow fun k => by rw [hdiag, inv_one, mul_one]; exact hy k

/-- `z k = (y k - ∑ j > k, U k j * z j) * (U k k)⁻¹` solves `U z = y`, `U` upper triangular with no zero pivot. -/
theorem backward_solves (U : Matrix (Fin n) (Fin n) α) (y z : Fin n → α)
    (hdiag : ∀ k, U k k ≠ 0) (hup : ∀ k j, j < k → U k j = 0)
    (hz : ∀ k, z k = (y k - ∑ j ∈ univ.filter (k < ·), U k j * z j) * (U k k)⁻¹) : U *ᵥ z = y := by
  funext k
  have hsplit : ∑ j, U k j * z j = U k k * z k + ∑ j ∈ univ.filter (k < ·), U k j * z j := by
    rw [← Finset.sum_filter_add_sum_filter_not univ (k < ·), add_comm]
    congr 1
    rw [Finset.sum_eq_single k]
    · intro j hj hjk
      have : j < k := lt_of_le_of_ne (not_lt.mp (Finset.mem_filter.mp hj).2) hjk
      rw [hup k j this, zero_mul]
    · intro h
      exact absurd (Finset.mem_filter.mpr ⟨mem_univ k, lt_irrefl k⟩) h
  show ∑ j, U k j * z j = y k
  rw [hsplit]
  have hk : U k k * z k = y k - ∑ j ∈ univ.filter (k < ·), U k j * z j := by
    rw [hz k, mul_comm, mul_assoc, inv_mul_cancel₀ (hdiag k), mul_one]
  rw [hk]
  ring

/-- `SparseFactors.solve`: `L y = P b`, `U z = y`, `x (colOf k) = z k` gives `A x = b`. -/
theorem solve_correct (A L U : Matrix (Fin n) (Fin n) α) (rowOf colOf : Equiv.Perm (Fin n))
    (hLU : A.submatrix rowOf colOf = L * U) (b x y z : Fin n → α)
    (hy : L *ᵥ y = b ∘ rowOf) (hz : U *ᵥ z = y) (hx : ∀ k, x (colOf k) = z k) : A *ᵥ x = b := by
  have h : A.submatrix rowOf colOf *ᵥ z = b ∘ rowOf := by
    rw [hLU, ← Matrix.mulVec_mulVec, hz, hy]
  funext i
  have hi := congrFun h (rowOf.symm i)
  simp only [Function.comp, Equiv.apply_symm_apply] at hi
  rw [← hi]
  show ∑ j, A i j * x j = ∑ k, A (rowOf (rowOf.symm i)) (colOf k) * z k
  rw [Equiv.apply_symm_apply, ← Equiv.sum_comp colOf]
  exact Finset.sum_congr rfl fun k _ => by rw [hx k]

/-- `SparseFactors.solveTransposed`: `Uᵀ y = Qᵀ b`, `Lᵀ z = y`, `x (rowOf k) = z k` gives `Aᵀ x = b`. -/
theorem solveTransposed_correct (A L U : Matrix (Fin n) (Fin n) α) (rowOf colOf : Equiv.Perm (Fin n))
    (hLU : A.submatrix rowOf colOf = L * U) (b x y z : Fin n → α)
    (hy : Uᵀ *ᵥ y = b ∘ colOf) (hz : Lᵀ *ᵥ z = y) (hx : ∀ k, x (rowOf k) = z k) : Aᵀ *ᵥ x = b := by
  refine solve_correct Aᵀ Uᵀ Lᵀ colOf rowOf ?_ b x y z hy hz hx
  rw [← Matrix.transpose_mul, ← hLU]
  rfl

/-- What solves `Aᵀ x = e_p` is row `p` of the inverse (`SubSystem.inverseRow`), symmetric `A` or not. -/
theorem solveTransposed_row (A : Matrix (Fin n) (Fin n) α) (hA : IsUnit A.det) (p : Fin n) (x : Fin n → α)
    (hx : Aᵀ *ᵥ x = Pi.single p 1) : x = A⁻¹ p := by
  have h1 : A⁻¹ᵀ * Aᵀ = 1 := by
    rw [← Matrix.transpose_mul, Matrix.mul_nonsing_inv A hA, Matrix.transpose_one]
  have h2 : x = A⁻¹ᵀ *ᵥ Pi.single p 1 := by
    rw [← hx, Matrix.mulVec_mulVec, h1, Matrix.one_mulVec]
  rw [h2]
  funext q
  simp [Matrix.mulVec, dotProduct, Pi.single_apply]

/-- `A` is regular exactly when every pivot is nonzero. -/
theorem regular_iff_pivots (A L U : Matrix (Fin n) (Fin n) α) (rowOf colOf : Equiv.Perm (Fin n))
    (hLU : A.submatrix rowOf colOf = L * U)
    (hLdiag : ∀ k, L k k = 1) (hlow : ∀ k j, k < j → L k j = 0) (hup : ∀ k j, j < k → U k j = 0) :
    A.det ≠ 0 ↔ ∀ k, U k k ≠ 0 := by
  have hL : L.det = 1 := by
    rw [Matrix.det_of_isLowerTriangular L (fun i j h => hlow i j h)]
    simp [hLdiag]
  have hU : U.det = ∏ k, U k k := Matrix.det_of_isUpperTriangular (fun i j h => hup i j h)
  have hdet : (A.submatrix rowOf colOf).det = ∏ k, U k k := by rw [hLU, Matrix.det_mul, hL, one_mul, hU]
  have hsub : A.submatrix rowOf colOf = (A.submatrix id colOf).submatrix rowOf id := rfl
  rw [hsub, Matrix.det_permute, Matrix.det_permute'] at hdet
  have hs : ∀ σ : Equiv.Perm (Fin n), ((Equiv.Perm.sign σ : ℤ) : α) ≠ 0 := fun σ => by
    rcases Int.units_eq_one_or (Equiv.Perm.sign σ) with h | h <;> simp [h]
  rw [← Finset.prod_ne_zero_iff.trans ⟨fun h k => h k (mem_univ k), fun h k _ => h k⟩, ← hdet]
  constructor
  · intro h
    exact mul_ne_zero (hs rowOf) (mul_ne_zero (hs colOf) h)
  · intro h h0
    exact h (by rw [h0, mul_zero, mul_zero])

/-- Threshold pivoting (`THRESHOLD` = `t`): with the pivot `p` at least `t` times the size of its row's entry `c`, clearing
    a row's entry `f` under it changes that row's entry `a` to at most `(1 + 1/t)` times the largest size `m` so far. -/
theorem growth_step (a c f p m t : ℝ) (ht : 0 < t) (hp : p ≠ 0) (hpiv : t * |c| ≤ |p|)
    (ha : |a| ≤ m) (hf : |f| ≤ m) : |a - f / p * c| ≤ (1 + 1 / t) * m := by
  have hp' : 0 < |p| := abs_pos.mpr hp
  have hcp : |c| / |p| ≤ 1 / t := by
    rw [div_le_div_iff₀ hp' ht]
    linarith [mul_comm t |c|]
  have hm : 0 ≤ m := le_trans (abs_nonneg a) ha
  have h1 : |f / p * c| = |f| * (|c| / |p|) := by
    rw [abs_mul, abs_div]; ring
  have h2 : |f / p * c| ≤ m * (1 / t) := by
    rw [h1]
    exact mul_le_mul hf hcp (by positivity) hm
  calc |a - f / p * c| ≤ |a| + |f / p * c| := abs_sub a (f / p * c)
    _ ≤ m + m * (1 / t) := add_le_add ha h2
    _ = (1 + 1 / t) * m := by ring

/-- A `v` that drives no current makes `A` singular: every node's voltage raised alike, where there is no path to ground. -/
theorem floating_singular (A : Matrix (Fin n) (Fin n) α) (v : Fin n → α) (hv : v ≠ 0) (h : A *ᵥ v = 0) : A.det = 0 :=
  Matrix.exists_mulVec_eq_zero_iff.mp ⟨v, hv, h⟩

/-- ... and what solves it solves it at any common voltage `c` too: voltages across parts are its answer, not to ground. -/
theorem floating_shift (A : Matrix (Fin n) (Fin n) α) (v x b : Fin n → α) (h : A *ᵥ v = 0) (hx : A *ᵥ x = b) (c : α) :
    A *ᵥ (x + c • v) = b := by
  rw [Matrix.mulVec_add, Matrix.mulVec_smul, h, smul_zero, add_zero, hx]

end MnaSpec.SparseLU
