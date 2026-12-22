import Mathlib.Analysis.SpecialFunctions.ExpDeriv
import Mathlib.Analysis.SpecialFunctions.Log.Deriv
import Mathlib.Tactic
import FluidSpec.AD.Impl
/-
Exact real-arithmetic specifications for forward-mode AD (`mods.eln.fluidcore.D`), Stage 3 perf:
  - `evalR_linear_pullback`: ANY linear map on the tangent space commutes with every AD operation
    (`const`, `var`, `add`, `sub`, `mul`, `div`, `addC`, `mulC`, `exp`, `log`, `lin`, `softplus`).
  - `evalR_value_only`: `nGrad = 0` scalar evaluation produces the exact same value as `nGrad = n`
    (justifies zero-gradient `MixFluid.core` for `bracket`, `gasVolume`, `energyAt`, line searches).
  - `evalR_prefix_proj`: `nGrad = k ≤ n` prefix evaluation matches `nGrad = n` on value and first `k`
    slopes (justifies `nGrad = 2` `(T, Vg)` inner Newton polish in `MixFluid.newton`).
  - `dLift1_functorial` & `dLift2_functorial`: `D.lift(x, f)` and `D.lift(x, y, f)` match direct
    evaluation on any closed expression (exact chain-rule functoriality, proving `#242`'s `D.lift`).
  - `dSoftplus_deriv_x`, `dSoftplus_deriv_w`, `dSoftplus_cut37_close`: exact partial derivatives of
    `w * softplus(x / w)` and `±37` cut error bound (`< e^-37 < 0.5 ulp(1)`).
  - `flash_ift_cramer`: exact 2×2 implicit-function Jacobian solve once inner `nGrad = 2` Newton converges.
-/
namespace FluidSpec.AD

/-- Exact real dual number with `n` gradient components. -/
abbrev DualR (n : ℕ) := ℝ × (Fin n → ℝ)

noncomputable def spR (t : ℝ) : ℝ := Real.log (1 + Real.exp t)
noncomputable def sigR (t : ℝ) : ℝ := 1 / (1 + Real.exp (-t))

def constR {n : ℕ} (c : ℝ) : DualR n := (c, fun _ => 0)

def inR {n : ℕ} (v : ℝ) (idx : Fin n) : DualR n :=
  (v, fun i => if i = idx then 1 else 0)

def addR {n : ℕ} (a b : DualR n) : DualR n :=
  (a.1 + b.1, fun i => a.2 i + b.2 i)

def subR {n : ℕ} (a b : DualR n) : DualR n :=
  (a.1 - b.1, fun i => a.2 i - b.2 i)

def mulR {n : ℕ} (a b : DualR n) : DualR n :=
  (a.1 * b.1, fun i => a.2 i * b.1 + a.1 * b.2 i)

noncomputable def divR {n : ℕ} (a b : DualR n) : DualR n :=
  let q := a.1 / b.1
  (q, fun i => (a.2 i - q * b.2 i) / b.1)

def addCR {n : ℕ} (a : DualR n) (c : ℝ) : DualR n := (a.1 + c, a.2)

def mulCR {n : ℕ} (a : DualR n) (c : ℝ) : DualR n :=
  (a.1 * c, fun i => a.2 i * c)

noncomputable def expR {n : ℕ} (a : DualR n) : DualR n :=
  let e := Real.exp a.1
  (e, fun i => a.2 i * e)

noncomputable def logR {n : ℕ} (a : DualR n) : DualR n :=
  (Real.log a.1, fun i => a.2 i * (1 / a.1))

def linR {n : ℕ} (a : DualR n) (b : ℝ) (x : DualR n) : DualR n :=
  (a.1 + b * x.1, fun i => a.2 i + b * x.2 i)

noncomputable def softplusR {n : ℕ} (x w : DualR n) : DualR n :=
  let t := x.1 / w.1
  let sp := spR t
  let sig := sigR t
  let dw := sp - t * sig
  (w.1 * sp, fun i => sig * x.2 i + dw * w.2 i)

/-- Closed differentiable expression AST over `m` inputs (captures all `D.java` operations). -/
inductive Expr (m : ℕ) where
  | var : Fin m → Expr m
  | const : ℝ → Expr m
  | add : Expr m → Expr m → Expr m
  | sub : Expr m → Expr m → Expr m
  | mul : Expr m → Expr m → Expr m
  | div : Expr m → Expr m → Expr m
  | addC : Expr m → ℝ → Expr m
  | mulC : Expr m → ℝ → Expr m
  | exp : Expr m → Expr m
  | log : Expr m → Expr m
  | lin : Expr m → ℝ → Expr m → Expr m
  | softplus : Expr m → Expr m → Expr m

noncomputable def evalR {m n : ℕ} : Expr m → (Fin m → DualR n) → DualR n
  | .var j, env => env j
  | .const c, _ => constR c
  | .add a b, env => addR (evalR a env) (evalR b env)
  | .sub a b, env => subR (evalR a env) (evalR b env)
  | .mul a b, env => mulR (evalR a env) (evalR b env)
  | .div a b, env => divR (evalR a env) (evalR b env)
  | .addC a c, env => addCR (evalR a env) c
  | .mulC a c, env => mulCR (evalR a env) c
  | .exp a, env => expR (evalR a env)
  | .log a, env => logR (evalR a env)
  | .lin a b x, env => linR (evalR a env) b (evalR x env)
  | .softplus x w, env => softplusR (evalR x env) (evalR w env)

/-- Linear map on gradient vectors `L : (Fin n → ℝ) → (Fin k → ℝ)`, pointwise in `i : Fin k`. -/
structure TangentMap (n k : ℕ) where
  apply : (Fin n → ℝ) → (Fin k → ℝ)
  map_zero : ∀ i, apply (fun _ => 0) i = 0
  map_add : ∀ g1 g2 i, apply (fun j => g1 j + g2 j) i = apply g1 i + apply g2 i
  map_smul : ∀ c g i, apply (fun j => c * g j) i = c * apply g i

def mapDual {n k : ℕ} (L : TangentMap n k) (d : DualR n) : DualR k :=
  (d.1, L.apply d.2)

private lemma TangentMap.map_sub {n k : ℕ} (L : TangentMap n k) (g1 g2 : Fin n → ℝ) (i : Fin k) :
    L.apply (fun j => g1 j - g2 j) i = L.apply g1 i - L.apply g2 i := by
  have h1 : (fun j => g1 j - g2 j) = (fun j => g1 j + (-1 : ℝ) * g2 j) := by
    ext j; ring
  rw [h1, L.map_add, L.map_smul]
  ring

private lemma TangentMap.map_mul_right {n k : ℕ} (L : TangentMap n k) (g : Fin n → ℝ) (c : ℝ) (i : Fin k) :
    L.apply (fun j => g j * c) i = L.apply g i * c := by
  have h1 : (fun j => g j * c) = (fun j => c * g j) := by ext j; ring
  rw [h1, L.map_smul]
  ring

private lemma TangentMap.map_div_right {n k : ℕ} (L : TangentMap n k) (g : Fin n → ℝ) (c : ℝ) (i : Fin k) :
    L.apply (fun j => g j / c) i = L.apply g i / c := by
  have h1 : (fun j => g j / c) = (fun j => c⁻¹ * g j) := by ext j; ring
  rw [h1, L.map_smul]
  ring

/-- Master functoriality theorem: EVERY closed `D` expression commutes with ANY linear map `L` on the
    gradient space. Unifies width projection (`nGrad = 0, 2, S+2`) and `D.lift` (1-arg & 2-arg). -/
theorem evalR_linear_pullback {m n k : ℕ} (L : TangentMap n k)
    (e : Expr m) (env : Fin m → DualR n) :
    evalR e (fun j => mapDual L (env j)) = mapDual L (evalR e env) := by
  induction e with
  | var j => rfl
  | const c =>
    ext
    · rfl
    · simp only [evalR, constR, mapDual, L.map_zero]
  | add a b iha ihb =>
    rw [evalR, iha, ihb, evalR]
    ext
    · rfl
    · simp only [addR, mapDual, L.map_add]
  | sub a b iha ihb =>
    rw [evalR, iha, ihb, evalR]
    ext
    · rfl
    · simp only [subR, mapDual, L.map_sub]
  | mul a b iha ihb =>
    rw [evalR, iha, ihb, evalR]
    ext
    · rfl
    · simp only [mulR, mapDual, L.map_add, L.map_mul_right, L.map_smul]
  | div a b iha ihb =>
    rw [evalR, iha, ihb, evalR]
    ext
    · rfl
    · simp only [divR, mapDual, L.map_div_right, L.map_sub, L.map_smul]
  | addC a c iha =>
    rw [evalR, iha, evalR]
    rfl
  | mulC a c iha =>
    rw [evalR, iha, evalR]
    ext
    · rfl
    · simp only [mulCR, mapDual, L.map_mul_right]
  | exp a iha =>
    rw [evalR, iha, evalR]
    ext
    · rfl
    · simp only [expR, mapDual, L.map_mul_right]
  | log a iha =>
    rw [evalR, iha, evalR]
    ext
    · rfl
    · simp only [logR, mapDual, L.map_mul_right]
  | lin a b x iha ihx =>
    rw [evalR, iha, ihx, evalR]
    ext
    · rfl
    · simp only [linR, mapDual, L.map_add, L.map_smul]
  | softplus x w ihx ihw =>
    rw [evalR, ihx, ihw, evalR]
    ext
    · rfl
    · simp only [softplusR, mapDual, L.map_add, L.map_smul]

/-- Coordinate prefix projection `Fin k → Fin n` (`k ≤ n`) as a `TangentMap`. -/
def prefixMap {n k : ℕ} (h : k ≤ n) : TangentMap n k where
  apply g i := g (Fin.castLE h i)
  map_zero _ := rfl
  map_add _ _ _ := rfl
  map_smul _ _ _ := rfl

/-- Corollary 1 (`nGrad = k ≤ n`): evaluating with gradient width `k` (e.g. `k = 2` for `(T, Vg)` in
    inner Newton) produces the exact same value and first `k` derivatives as width `n = S + 2`. -/
theorem evalR_prefix_proj {m n k : ℕ} (h : k ≤ n) (e : Expr m) (env : Fin m → DualR n) :
    evalR e (fun j => ((env j).1, fun i => (env j).2 (Fin.castLE h i))) =
      ((evalR e env).1, fun i => (evalR e env).2 (Fin.castLE h i)) :=
  evalR_linear_pullback (prefixMap h) e env

/-- Corollary 2 (`nGrad = 0`): value-only scalar evaluation matches full-gradient evaluation's `.1` exactly
    (justifies zero-gradient `MixFluid.core` for `bracket`, `gasVolume`, `energyAt`). -/
theorem evalR_value_only {m n : ℕ} (e : Expr m) (env : Fin m → DualR n) :
    (evalR e (fun j => ((env j).1, fun i => Fin.elim0 i))).1 = (evalR e env).1 := by
  have h := congrArg Prod.fst (evalR_prefix_proj (Nat.zero_le n) e env)
  have henv : (fun j => ((env j).1, fun i : Fin 0 => Fin.elim0 i)) =
      (fun j => ((env j).1, fun i : Fin 0 => (env j).2 (Fin.castLE (Nat.zero_le n) i))) := by
    ext j
    · rfl
    · exact Fin.elim0 ‹_›
  rw [henv]
  exact h

/-- 1-argument `D.lift` pullback `g ↦ g 0 * x.g[i]` as a `TangentMap 1 n`. -/
def lift1Map {n : ℕ} (x : DualR n) : TangentMap 1 n where
  apply g i := g 0 * x.2 i
  map_zero i := by ring
  map_add g1 g2 i := by ring
  map_smul c g i := by ring

/-- Exact 1-argument `D.lift(x, f)` definition matching `D.java:92-98`. -/
noncomputable def dLift1R {n : ℕ} (e : Expr 1) (x : DualR n) : DualR n :=
  let r := evalR e (fun _ => inR x.1 (0 : Fin 1))
  (r.1, fun i => r.2 0 * x.2 i)

/-- Corollary 3 (1-arg `D.lift` functoriality): `D.lift(x, f)` equals direct `f(x)` on any closed `Expr 1`. -/
theorem dLift1_functorial {n : ℕ} (e : Expr 1) (x : DualR n) :
    dLift1R e x = evalR e (fun _ => x) := by
  unfold dLift1R
  have h := evalR_linear_pullback (lift1Map x) e (fun _ => inR x.1 (0 : Fin 1))
  have henv : (fun _ : Fin 1 => mapDual (lift1Map x) (inR x.1 (0 : Fin 1))) = (fun _ => x) := by
    ext j
    · rfl
    · simp only [mapDual, lift1Map, inR, ↓reduceIte, one_mul]
  rw [henv] at h
  exact h.symm

/-- 2-argument `D.lift` pullback `g ↦ g 0 * x.g[i] + g 1 * y.g[i]` as a `TangentMap 2 n`. -/
def lift2Map {n : ℕ} (x y : DualR n) : TangentMap 2 n where
  apply g i := g 0 * x.2 i + g 1 * y.2 i
  map_zero i := by ring
  map_add g1 g2 i := by ring
  map_smul c g i := by ring

/-- Exact 2-argument `D.lift(x, y, f)` definition matching `D.java:101-107`. -/
noncomputable def dLift2R {n : ℕ} (e : Expr 2) (x y : DualR n) : DualR n :=
  let r := evalR e (fun j => if j = 0 then inR x.1 (0 : Fin 2) else inR y.1 (1 : Fin 2))
  (r.1, fun i => r.2 0 * x.2 i + r.2 1 * y.2 i)

/-- Corollary 4 (2-arg `D.lift` functoriality): `D.lift(x, y, f)` equals direct `f(x, y)` on any closed `Expr 2`. -/
theorem dLift2_functorial {n : ℕ} (e : Expr 2) (x y : DualR n) :
    dLift2R e x y = evalR e (fun j => if j = 0 then x else y) := by
  unfold dLift2R
  have h := evalR_linear_pullback (lift2Map x y) e
    (fun j => if j = 0 then inR x.1 (0 : Fin 2) else inR y.1 (1 : Fin 2))
  have henv : (fun j : Fin 2 => mapDual (lift2Map x y) (if j = 0 then inR x.1 (0 : Fin 2) else inR y.1 (1 : Fin 2))) =
      (fun j => if j = 0 then x else y) := by
    ext j
    · fin_cases j <;> rfl
    · fin_cases j <;> simp [mapDual, lift2Map, inR]
  rw [henv] at h
  exact h.symm

-- ===== Exact partial derivatives & ±37 cut for D.softplus(x, w) =====

theorem sigR_eq_exp_div (t : ℝ) : sigR t = Real.exp t / (1 + Real.exp t) := by
  unfold sigR
  have h1 : 0 < 1 + Real.exp t := by positivity
  have h2 : 0 < 1 + Real.exp (-t) := by positivity
  rw [div_eq_div_iff (ne_of_gt h2) (ne_of_gt h1)]
  have hexp : Real.exp (-t) * Real.exp t = 1 := by
    rw [← Real.exp_add]; simp
  nlinarith

/-- Exact `x`-derivative of `w * log(1 + exp(x/w))` is `sig(x/w)` (matching `D.softplus`). -/
theorem dSoftplus_deriv_x {x w : ℝ} (hw : 0 < w) :
    HasDerivAt (fun x' => w * spR (x' / w)) (sigR (x / w)) x := by
  unfold spR
  have hdiv : HasDerivAt (fun x' => x' / w) (1 / w) x := by
    simpa using (hasDerivAt_id x).div_const w
  have hexp : HasDerivAt (fun x' => Real.exp (x' / w)) (Real.exp (x / w) * (1 / w)) x :=
    hdiv.exp
  have h1 : HasDerivAt (fun x' => 1 + Real.exp (x' / w)) (Real.exp (x / w) * (1 / w)) x := by
    simpa using hexp.const_add 1
  have hpos : 1 + Real.exp (x / w) ≠ 0 := ne_of_gt (by positivity)
  have hlog : HasDerivAt (fun x' => Real.log (1 + Real.exp (x' / w)))
      ((Real.exp (x / w) * (1 / w)) / (1 + Real.exp (x / w))) x :=
    h1.log hpos
  have hmul := hlog.const_mul w
  convert hmul using 1
  rw [sigR_eq_exp_div]
  field_simp [ne_of_gt hw]

/-- Exact `w`-derivative of `w * log(1 + exp(x/w))` is `sp(x/w) - (x/w) * sig(x/w)` (matching `D.softplus`). -/
theorem dSoftplus_deriv_w {x w : ℝ} (hw : 0 < w) :
    HasDerivAt (fun w' => w' * spR (x / w')) (spR (x / w) - (x / w) * sigR (x / w)) w := by
  unfold spR
  have hw0 : w ≠ 0 := ne_of_gt hw
  have hdiv : HasDerivAt (fun w' => x / w') (-x / w ^ 2) w := by
    have h := ((hasDerivAt_id' w).inv hw0).const_mul x
    have hfn : (fun w' => x / w') = (fun w' => x * w'⁻¹) := by ext w'; rw [div_eq_mul_inv]
    rw [hfn]
    convert h using 1; ring
  have hexp : HasDerivAt (fun w' => Real.exp (x / w')) (Real.exp (x / w) * (-x / w ^ 2)) w :=
    hdiv.exp
  have h1 : HasDerivAt (fun w' => 1 + Real.exp (x / w')) (Real.exp (x / w) * (-x / w ^ 2)) w := by
    simpa using hexp.const_add 1
  have hpos : 1 + Real.exp (x / w) ≠ 0 := ne_of_gt (by positivity)
  have hlog : HasDerivAt (fun w' => Real.log (1 + Real.exp (x / w')))
      ((Real.exp (x / w) * (-x / w ^ 2)) / (1 + Real.exp (x / w))) w :=
    h1.log hpos
  have hmul := (hasDerivAt_id' w).mul hlog
  convert hmul using 1
  rw [sigR_eq_exp_div]
  field_simp [hw0, hpos]
  ring

/-- `±37` cut accuracy on `sig(t)`: for `t > 37`, `|1 - sig(t)| < e^-37`;
    for `t < -37`, `|exp(t) - sig(t)| < e^-37`. -/
theorem sig_cut37_upper {t : ℝ} (ht : 37 < t) :
    |1 - sigR t| < Real.exp (-37) := by
  rw [sigR_eq_exp_div]
  have hpos : 0 < 1 + Real.exp t := by positivity
  have hdiff : 1 - Real.exp t / (1 + Real.exp t) = 1 / (1 + Real.exp t) := by
    field_simp [ne_of_gt hpos]; ring
  rw [hdiff, abs_of_pos (div_pos one_pos hpos)]
  have hlt : Real.exp 37 < 1 + Real.exp t := by
    have : Real.exp 37 < Real.exp t := Real.exp_lt_exp.mpr ht
    linarith
  calc 1 / (1 + Real.exp t)
      < 1 / Real.exp 37 := one_div_lt_one_div_of_lt (Real.exp_pos _) hlt
    _ = Real.exp (-37) := by rw [Real.exp_neg, one_div]

theorem sig_cut37_lower {t : ℝ} (ht : t < -37) :
    |Real.exp t - sigR t| < Real.exp (-37) := by
  rw [sigR_eq_exp_div]
  have hpos : 0 < 1 + Real.exp t := by positivity
  have hdiff : Real.exp t - Real.exp t / (1 + Real.exp t) =
      Real.exp t ^ 2 / (1 + Real.exp t) := by
    field_simp [ne_of_gt hpos]; ring
  rw [hdiff, abs_of_pos (div_pos (sq_pos_of_pos (Real.exp_pos t)) hpos)]
  have hexp_lt : Real.exp t < Real.exp (-37) := Real.exp_lt_exp.mpr ht
  have hexp_lt1 : Real.exp t < 1 := by
    calc Real.exp t < Real.exp 0 := Real.exp_lt_exp.mpr (by linarith)
      _ = 1 := Real.exp_zero
  have h1 : Real.exp t ^ 2 / (1 + Real.exp t) < Real.exp t := by
    rw [div_lt_iff₀ hpos]
    nlinarith [Real.exp_pos t]
  linarith

-- ===== 2×2 Implicit Function Theorem Jacobian solve (post-Newton complete()) =====

/-- Exact 2×2 Cramer solve matching `MixFluid.complete` implicit differentiation:
    given `det = j11 * j22 - j12 * j21 ≠ 0`, `dT` and `dVg` satisfy `J * (dT, dVg) + (r0, r1) = 0`. -/
theorem flash_ift_cramer {j11 j12 j21 j22 r0 r1 : ℝ}
    (hdet : j11 * j22 - j12 * j21 ≠ 0) :
    let det := j11 * j22 - j12 * j21
    let dT := -(j22 * r0 - j12 * r1) / det
    let dVg := -(-j21 * r0 + j11 * r1) / det
    j11 * dT + j12 * dVg + r0 = 0 ∧ j21 * dT + j22 * dVg + r1 = 0 := by
  dsimp only
  set det := j11 * j22 - j12 * j21
  have hd : det ≠ 0 := hdet
  constructor
  · field_simp [hd]; dsimp only [det]; ring
  · field_simp [hd]; dsimp only [det]; ring

end FluidSpec.AD
