/-
The sparse factors' substitutions as `SparseFactors.solve` and `solveTransposed` run them (Lean core only, no Mathlib,
compiled into `speccheck`): the same operations in the same order, so the same doubles.
-/
namespace MnaSpec.SparseLU.Impl

/-- `P A Q = L U`: per step the row and the column of `A`, the rows of `L` (without its 1) and `U` (without its diagonal)
    as (step, value), and 1 over the pivots. -/
structure Factors (α : Type) where
  rowOf : Array Nat
  colOf : Array Nat
  l : Array (Array (Nat × α))
  u : Array (Array (Nat × α))
  invDiag : Array α

variable {α : Type} [Inhabited α] [Zero α] [One α] [Add α] [Sub α] [Mul α] [Div α]

def solve (f : Factors α) (b : Array α) : Array α := Id.run do
  let n := f.rowOf.size
  let mut y : Array α := Array.replicate n 0
  for k in [:n] do
    let mut v := b[f.rowOf[k]!]!
    for (j, a) in f.l[k]! do
      v := v - a * y[j]!
    y := y.set! k v
  for i in [:n] do
    let k := n - 1 - i
    let mut v := y[k]!
    for (j, a) in f.u[k]! do
      v := v - a * y[j]!
    y := y.set! k (v * f.invDiag[k]!)
  let mut x : Array α := Array.replicate n 0
  for k in [:n] do
    x := x.set! f.colOf[k]! y[k]!
  return x

def solveTransposed (f : Factors α) (b : Array α) : Array α := Id.run do
  let n := f.rowOf.size
  let mut y : Array α := Array.replicate n 0
  for k in [:n] do
    y := y.set! k b[f.colOf[k]!]!
  for k in [:n] do
    let v := y[k]! * f.invDiag[k]!
    y := y.set! k v
    for (j, a) in f.u[k]! do
      y := y.set! j (y[j]! - a * v)
  for i in [:n] do
    let k := n - 1 - i
    let v := y[k]!
    for (j, a) in f.l[k]! do
      y := y.set! j (y[j]! - a * v)
  let mut x : Array α := Array.replicate n 0
  for k in [:n] do
    x := x.set! f.rowOf[k]! y[k]!
  return x

/-- `L U`, dense, in elimination order. -/
def product (f : Factors α) : Array (Array α) := Id.run do
  let n := f.rowOf.size
  let mut out : Array (Array α) := Array.mkEmpty n
  let full (k : Nat) : Array (Nat × α) := f.u[k]!.push (k, 1 / f.invDiag[k]!)
  for k in [:n] do
    let mut row : Array α := Array.replicate n 0
    for (j, a) in full k do
      row := row.set! j (row[j]! + a)
    for (i, a) in f.l[k]! do
      for (j, c) in full i do
        row := row.set! j (row[j]! + a * c)
    out := out.push row
  return out

/-- Each step names a row and a column of its own, `L` is below the diagonal and `U` above it. -/
def wellFormed (f : Factors α) : Bool :=
  let n := f.rowOf.size
  let perm (p : Array Nat) : Bool := p.size == n && (List.range n).all fun i => p.contains i
  perm f.rowOf && perm f.colOf && f.l.size == n && f.u.size == n && f.invDiag.size == n
    && (List.range n).all fun k => f.l[k]!.all (fun (j, _) => j < k) && f.u[k]!.all (fun (j, _) => k < j && j < n)

end MnaSpec.SparseLU.Impl
