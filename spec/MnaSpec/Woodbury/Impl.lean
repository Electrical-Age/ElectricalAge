/-
Executable MNA linear algebra helpers (Lean core only — no Mathlib, compiled into `speccheck`).
Matches `SubSystem.luSolve` and `SubSystem.factor` (the low-rank update's small dense M), Woodbury rank-k solve &
`inverseAt`, and the symmetric-matrix Woodbury `inverseAt` corollary (`U^T A_0^{-1} = W^T`). `A_0` itself Java factors
sparse (`SparseLU/Impl.lean`); here it is factored dense, so `woodbury` vectors check the one against the other.
Polymorphic over `α` so `--control` can run with `Skew`.
-/
namespace MnaSpec.Woodbury.Impl

/-- Dense matrix-vector product `A * v`. -/
def matVec [Inhabited α] [Zero α] [Add α] [Mul α] (a : Array (Array α)) (v : Array α) : Array α :=
  a.map fun row =>
    (List.range row.size).foldl (fun acc j => acc + row[j]! * v[j]!) 0

/-- Forward & back substitution matching `SubSystem.luSolve`. -/
def luSolve [Inhabited α] [Zero α] [Add α] [Sub α] [Mul α]
    (lu : Array (Array α)) (perm : Array Nat) (invDiag rhs : Array α) : Array α := Id.run do
  let n := lu.size
  let mut x : Array α := Array.replicate n 0
  for i in [:n] do
    let mut v := rhs[perm[i]!]!
    let row := lu[i]!
    for k in [:i] do
      v := v - row[k]! * x[k]!
    x := x.set! i v
  for idx in [:n] do
    let i := n - 1 - idx
    let mut v := x[i]!
    let row := lu[i]!
    for k in [i + 1 : n] do
      v := v - row[k]! * x[k]!
    x := x.set! i (v * invDiag[i]!)
  return x

/-- Doolittle LU factorization with partial pivoting, matching `SubSystem.factor`. -/
def factorLU [Inhabited α] [Zero α] [One α] [Add α] [Sub α] [Mul α] [Div α] [LT α] [DecidableLT α]
    (absOf : α → α) (a : Array (Array α)) (tol : α) :
    Option (Array (Array α) × Array Nat × Array α) := Id.run do
  let n := a.size
  let mut lu := a
  let mut scale : α := 0
  for row in lu do
    for v in row do
      let av := absOf v
      if scale < av then scale := av
  let mut perm := Array.range n
  for c in [:n] do
    let mut p := c
    for r in [c + 1 : n] do
      if absOf (lu[p]![c]!) < absOf (lu[r]![c]!) then p := r
    if p != c then
      let tr := lu[c]!
      lu := (lu.set! c (lu[p]!)).set! p tr
      let tp := perm[c]!
      perm := (perm.set! c (perm[p]!)).set! p tp
    let piv := lu[c]![c]!
    if !(tol * scale < absOf piv) then
      return none
    for r in [c + 1 : n] do
      let f := lu[r]![c]! / piv
      let mut rr := lu[r]!
      rr := rr.set! c f
      let rc := lu[c]!
      for k in [c + 1 : n] do
        rr := rr.set! k (rr[k]! - f * rc[k]!)
      lu := lu.set! r rr
  let mut inv : Array α := Array.replicate n 0
  for i in [:n] do
    inv := inv.set! i ((1 : α) / lu[i]![i]!)
  return some (lu, perm, inv)

/-- Read `v[i]` for `some i`, or `0` for ground `none`. -/
def atOpt [Inhabited α] [Zero α] (v : Array α) : Option Nat → α
  | none => 0
  | some i => v[i]!

/-- Build rank-`k` Woodbury state `(W, mLu, mPerm, mInv)` for `A_0 + U D U^T` from `A_0`'s LU factors
    and changed resistor edges `(aPin, bPin, dg)`. -/
def woodburyBuild [Inhabited α] [Zero α] [One α] [Add α] [Sub α] [Mul α] [Div α] [LT α] [DecidableLT α]
    (absOf : α → α)
    (lu : Array (Array α)) (perm : Array Nat) (invDiag : Array α)
    (edges : Array (Option Nat × Option Nat × α)) (tol : α) :
    Option (Array (Array α) × Array (Array α) × Array Nat × Array α) := Id.run do
  let n := lu.size
  let k := edges.size
  let mut ws : Array (Array α) := Array.mkEmpty k
  for j in [:k] do
    let (oa, ob, _) := edges[j]!
    let mut u : Array α := Array.replicate n 0
    if let some a := oa then u := u.set! a (u[a]! + 1)
    if let some b := ob then u := u.set! b (u[b]! - 1)
    ws := ws.push (luSolve lu perm invDiag u)
  let mut m : Array (Array α) := Array.mkEmpty k
  for i in [:k] do
    let (oa, ob, di) := edges[i]!
    let mut row : Array α := Array.mkEmpty k
    for j in [:k] do
      let base : α := if i == j then 1 else 0
      row := row.push (base + di * (atOpt ws[j]! oa - atOpt ws[j]! ob))
    m := m.push row
  match factorLU absOf m tol with
  | none => return none
  | some (mLu, mPerm, mInv) => return some (ws, mLu, mPerm, mInv)

/-- Woodbury solve `x = (A_0 + U D U^T)^{-1} rhs` matching `SubSystem.multiplyAInvI`. -/
def woodburySolve [Inhabited α] [Zero α] [One α] [Add α] [Sub α] [Mul α] [Div α] [LT α] [DecidableLT α]
    (absOf : α → α)
    (a0 : Array (Array α)) (edges : Array (Option Nat × Option Nat × α))
    (rhs : Array α) (tol : α) : Option (Array α) := do
  let (lu, perm, invDiag) ← factorLU absOf a0 0
  let x0 := luSolve lu perm invDiag rhs
  if edges.isEmpty then return x0
  let (ws, mLu, mPerm, mInv) ← woodburyBuild absOf lu perm invDiag edges tol
  let k := edges.size
  let n := a0.size
  let mut mRhs : Array α := Array.mkEmpty k
  for i in [:k] do
    let (oa, ob, di) := edges[i]!
    mRhs := mRhs.push (di * (atOpt x0 oa - atOpt x0 ob))
  let c := luSolve mLu mPerm mInv mRhs
  let mut x := x0
  for j in [:k] do
    let y := c[j]!
    let w := ws[j]!
    for i in [:n] do
      x := x.set! i (x[i]! - w[i]! * y)
  return x

/-- Woodbury inverse entry `(A_0 + U D U^T)^{-1}_{p,q}` via the general formula (using `A_0^{-1}`).
    When `symmetric = true`, computes `U^T A_0^{-1}` as `W^T` (no `A_0^{-1}` row needed for `Z`,
    and column `q` of `A_0^{-1}` via a single `luSolve` on `e_q`). -/
def woodburyInverseAt [Inhabited α] [Zero α] [One α] [Add α] [Sub α] [Mul α] [Div α] [LT α] [DecidableLT α]
    (absOf : α → α) (symmetric : Bool)
    (a0 : Array (Array α)) (edges : Array (Option Nat × Option Nat × α))
    (p q : Nat) (tol : α) : Option α := do
  let n := a0.size
  let (lu, perm, invDiag) ← factorLU absOf a0 0
  let mut eq : Array α := Array.replicate n 0
  eq := eq.set! q 1
  let colQ := luSolve lu perm invDiag eq
  if edges.isEmpty then return colQ[p]!
  let (ws, mLu, mPerm, mInv) ← woodburyBuild absOf lu perm invDiag edges tol
  let k := edges.size
  let mut rhs : Array α := Array.mkEmpty k
  for i in [:k] do
    let (oa, ob, di) := edges[i]!
    if symmetric then
      -- Symmetric corollary: (U^T A_0^{-1})_{i, q} = (W^T)_{i, q} = W[q, i]
      rhs := rhs.push (di * ws[i]![q]!)
    else
      -- General: (U^T A_0^{-1})_{i, q} = (A_0^{-1})_{a_i, q} - (A_0^{-1})_{b_i, q}
      rhs := rhs.push (di * (atOpt colQ oa - atOpt colQ ob))
  let zColQ := luSolve mLu mPerm mInv rhs
  let mut v := colQ[p]!
  for j in [:k] do
    v := v - ws[j]![p]! * zColQ[j]!
  return v

end MnaSpec.Woodbury.Impl
