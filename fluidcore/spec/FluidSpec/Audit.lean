import Lean
import FluidSpec
import MnaSpec
/-
Automated full-namespace axiom audit: walks every theorem under `FluidSpec.*` (and `MnaSpec.*` once added) and fails
if any theorem depends on anything outside Lean's three standard axioms (`propext`, `Classical.choice`, `Quot.sound`) —
catching `sorryAx` or custom axioms even on warm `lake build` runs, with no manual list that can go stale.
-/
open Lean

private def allowedAxioms : List Name := [`propext, `Classical.choice, `Quot.sound]

private def auditedRoots : List Name := [`FluidSpec, `MnaSpec]

#eval show CoreM Unit from do
  let env ← getEnv
  let mut checked : Nat := 0
  let mut bad : Array (Name × List Name) := #[]
  let names := env.constants.fold (init := (#[] : Array Name)) fun acc name cinfo =>
    if auditedRoots.contains name.getRoot then
      match cinfo with
      | .thmInfo _ =>
        if !name.isInternal && !name.isInternalDetail then acc.push name else acc
      | _ => acc
    else acc
  for name in names do
    let axs ← collectAxioms name
    let extra := axs.toList.filter (fun a => !allowedAxioms.contains a)
    checked := checked + 1
    if !extra.isEmpty then
      bad := bad.push (name, extra)
  if checked == 0 then
    throwError "Audit failed: found 0 theorems under {auditedRoots}"
  if !bad.isEmpty then
    let mut msg := "Audit failed: theorems with disallowed axioms:\n"
    for (n, ex) in bad do
      msg := msg ++ s!"  {n}: {ex}\n"
    throwError msg
  IO.println s!"Audit OK: {checked} theorems across {auditedRoots}, standard axioms only"
