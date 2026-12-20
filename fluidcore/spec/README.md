# The fluid core's spec, machine-checked

What the fluid core guarantees, stated and proven in [Lean 4](https://lean-lang.org) with Mathlib. The solver's
safety rests on one design choice: every step ends in `Limiter.apply`, which moves amounts between nodes whatever
Newton reached. So the guarantees are theorems about that function and about how a step calls it, and they hold
whether or not Newton converged.

The Lean limiter (`FluidSpec/Limiter/Impl.lean`) is one definition used twice:

- **proven** over any ordered field (the rationals, the reals), and
- **run** on doubles against calls recorded from the Java tests, where its scales and results must equal Java's bit
  for bit. That is what ties the proofs to the Java.

## Checking it

`fluidcore/spec/check.sh` (needs `lake` from elan, and the JDKs the Gradle build needs; a few minutes once Mathlib's
prebuilt files are fetched, which it does the first time). It:

1. records a sample of `Limiter.apply` calls from `LimiterTest` and the random-network tests (with rings; once with
   16 scaling passes, once with 2 so that silencing and raising are reached often);
2. builds the proofs and the worked examples, and fails if any theorem rests on anything but Lean's three standard
   axioms (an unfinished proof would show there as `sorryAx`);
3. runs the Lean limiter on the recorded calls and compares bits;
4. runs it again with one division computed as a multiplication by the inverse, which must be noticed.

Last run (2026-11-16, 80 theorems): 1256 calls (153 unlimited, 759 scaled, 26 scaled until the last allowed pass, 318
with nodes silenced and scales raised again), no difference; the changed arithmetic differed on 237. One branch is in no recorded call: the
limiter's last resort, all scales to zero when silencing has run as many passes as there are cells. Java's comment
says it is never reached; the proofs cover it all the same.

## What is proven

Cells are (node, component); a node's last component is its energy, the others are masses. A *move* takes an amount
from one cell to another, or to or from outside (a fixed node, a heater). `Limiter.apply` scales each cell's sends
of a mass by a factor from 0 to 1 and applies the moves.

| | Statement | Lean | Java |
|---|---|---|---|
| T1 | **Conservation.** For any set of cells, the total after = the total before + what moves brought in from outside the set - what they took out. Whatever the scales; energy included. If every move has both ends in the set or neither, the total is unchanged. | `conservation`, `apply_balance`, `apply_conserves` | `Limiter.apply` |
| T2 | **Positivity.** Every mass ends no lower than min(where it started, -(SLACK - 1) x what the cell had available). Without slack: a mass that starts at 0 or more ends at 0 or more. | `apply_mass_bound`, `apply_mass_nonneg` | `Limiter.apply` |
| | The scales used pass the check (no cell sends more than SLACK x what it has), and are between 0 and 1, whichever way they were found: scaling down, silencing, raising, any pass counts. T2 follows from the check alone. | `scales_spec` (`settle_spec`, `raise_spec`) | `Limiter.scales` |
| | Raising stops early in Java when a pass changes nothing; going on would change nothing. | `raise_fixed` | the `break` in `scales` |
| T3 | **No interference.** If no cell over-sends at full scale, every scale is 1, no pass runs and every move is applied in full. | `apply_unlimited` | `Limiter.apply` |
| T4 | **Flux form.** Applied in full, the moves that `Network.move` makes of signed flows change each cell by exactly the sum of the flows into it minus those out of it: the step ends at Y0 + dt F(Y_iter). | `applyAt_flows` | `Network.finish`, `Network.move` |
| T5 | **Energy follows mass.** A limited move is never reversed or enlarged (0 <= moved <= asked), energy included. The energy an edge's flow carries is not moved at all if none of that edge's masses are, and is moved in full if all of them are. | `effOf_bounds`, `energy_held`, `energy_full` | `Limiter.apply` |
| S1 | **A whole step conserves.** A step is a sequence of `apply` calls, each from where the last ended (the whole step, or halves, quarters, ... after a failed solve). T1 holds across all of them. | `Step.run_conserves` | `Network.step`, `substep` |
| S2 | **A whole step keeps masses positive.** As T2, and the slack does not add up over the calls: the bound is -(SLACK - 1) x the most the cell had available in any one call. | `Step.run_mass_nonneg`, `Step.run_mass_bound` | `Network.step`, `substep` |
| S3 | **The predicted state** has no mass lower than at the step's start, or than 0. | `Step.predict_mass` | `Network.predict` |
| S4 | **Every state Newton tries** has no mass lower than the state it stepped from, or than 0 (at any length the line search can pick). With S3: within one solve, the fluid's equations of state are never asked about a mass below min(its value when the solve started, 0). A solve starts from the step's start or from an earlier call's result, so with S2 that is never below min(the step's start, -(SLACK - 1) x what the cell had available in a call). | `Step.trial_mass` | the "fraction to the boundary with a floor" loop in `Network.newton` |
| S5 | **Sub-steps sized as they go** (the game) never cover more than the step's time and never go back, whatever converged; where every solve converges, two halves cover it. The calls made are a sequence as in S1 and S2, which hold of it. | `Step.adaptive_bounds`, `Step.adaptive_all` | `Network.adaptive` |
| S6 | **No time is lost unseen.** A tick's time plus what earlier steps left undone = what the step covered + what is owed after + what was dropped over the cap; the game asks for at most two ticks' time in one on the server thread (background steps cap at `MAX_SPAN = 20` ticks). | `Step.owed_books` | `CoreStep.begin`, `CoreStep.complete` |

What an edge carries (over the real numbers; `g` an edge's conductance, `dp` the pressure difference across it, `S`
the band `SPLIT_DP`):

| | Statement | Lean (`Flux.`) | Java |
|---|---|---|---|
| F1 | **A pipe's two streams** (q+ from a carrying a's draw, q- from b carrying b's) are never negative and differ by exactly g dp. At rest each is g S ln 2. Java's cuts 30 bands either side of rest change each stream by at most g S e^-30 (1e-13 of g S) and the net flow by nothing. An edge turned round has the mirrored streams: exactly within the cuts, to 2 g S e^-30 beyond. A check valve passes one forward stream: nothing at or against balance, exactly; never more than a pipe's g max(0, dp), never less than a pipe's at about 1.8 bands less; and nothing backward. (Its shape is a softplus one band late less its tangent at balance; softplus lies above its tangents.) | `streams_nonneg`, `streams_net`, `streams_rest`, `streams_close`, `streams_mirror_band`, `streams_mirror`, `softplus_tangent`, `checkSp_spec`, `checkStreams_spec` | `Network.streams`, `checkSp` |
| F2 | **What they carry.** Where both ends draw the same mix, the edge carries the net flow of it: nothing at rest, no mixing by the return stream. An end sends no species its draw has none of. The mass moved is q+ x (a's shares' sum) - q- x (b's): the net flow less what the shares leave out (below). | `carried_same`, `carried_has`, `carried_total`, `carried_total_gap` | `Network.flux` |
| F3 | **Conduction** never lowers entropy (heat goes from hot to cold), and a node's part in it is a share from 0 to under 1. | `conduction_entropy`, `wetted_bounds` | `Network.conduction`, `wetted` |
| F4 | **The exchange** (liquid down through an opening, gas up) runs only when the liquid is the denser, and never lifts mass. The liquid sent down fills exactly the volume Q exchanged, also where the opening sees several layers at once; the gas brought up is the share Q / Vg of the lower node's real gas. | `exchangeQ_nonneg`, `exchangeQ_pos`, `exchanged_down`, `exchanged_liquid_volume`, `exchanged_gas` | `Network.exchangeFlux`, `MixFluid.rhoLiquid` |
| F5 | **Windows.** A port's window is a share from 0 to 1 and never falls as the surface rises. The layers' shares of a draw are not negative and, with the gas's, make one whole; so a draw's shares sum to 1 less the gas part's cushion share. | `smoothStep_bounds`, `smoothStep_mono`, `window_mono`, `layerShare_nonneg`, `layerShare_total`, `draw_total` | `Network.smoothStep`, `MixFluid.drawD` |
| F6 | **Rest.** A state where every net flux is zero solves the step from itself, whatever the step's length. | `rest_iff` | `Network.residual` |
| F7 | **One-way devices shut exactly.** A pump passes nothing against its shut-off head or more, so it lifts no closed vessel past it; its flow is never negative and never more than its curve's. A reducing regulator passes nothing once its outlet is at its set point or its inlet's pressure; a relief regulator nothing until its inlet is over its set point and its outlet. A turbine passes nothing unless its inlet is over its outlet, and never more than the ellipse law's c sqrt(rho (p_a^2 - p_b^2) / p_a). A gas-only edge passes its stream times the share of its port above the liquid: nothing under it. (A gas-only relief regulator, a Flare Stack's tip, carries its node's gas draw at the regulator's flow instead; its device's float shuts it near full. F7's regulator statements hold of its flow as of any regulator's.) None passes anything backward. | `checkGate_spec`, `checkRoot_spec`, `pumpFlow_spec`, `reducing_spec`, `relief_spec`, `turbineFlow_spec`, `gasOnly_spec` | `Network.pumpStreams`, `regulatorFlow`, `turbineFlow`, `streams` |
| F8 | **A prescribed flow shuts exactly at its gates.** A FLOW edge (a device's source or sink) passes rate x sigma(M / (rate tau)) x its gates, sigma(x) = x / (1 + x^4)^(1/4): nothing once a's port is at or under its minPa or b's at or over its maxPa; never negative, never more than its rate, and never more than M / tau, so from a node with nothing to draw it takes nothing. sigma is a share from 0 to 1 and never more than x. (A gate left unset is 1; a fixed a passes its rate x its gates.) | `flowSigma_spec`, `flow_spec` | `Network.flowRate`, `flowSigma` |

These are about the formulas as transcribed, and assume of the fluids what `FluxShapeTest` checks in doubles on
random networks as they run: shares not negative and summing to at most 1, the liquid's shares to 1, windows in
[0, 1], densities positive.

F8 has `FlowTest` beside it: exact sources, sinks that never take a node below zero and book what left, gates
that hold, and random networks with sources, sinks and flows between nodes that conserve with no failed step.
F7, S5 and S6 have a gate family in doubles beside them: `GateFamilyTest` steps random networks whose edges include
liquid and gas pumps, turbines, reducing and relief regulators and gas-only valves, half of them with a heated node,
under the game's settings (CUT_SHORT, MAX_DEPTH 8). It asserts what the statements give together: masses kept,
energy kept less the turbines' work plus the heat and the pumps' work, no negative mass, no pump, turbine or one-way
edge running backward, and no step failed or cut short (400 networks with rings x 600 steps, 2026-11-15).

Two things they make plain:

- **The air cushion is never drawn.** Every node's gas holds a fixed cushion of air (1e-6 kg/m^3) that is not part
  of its contents, and the gas's shares leave it out. So an edge drawing gas moves a little less mass than the
  flow `Edge.flow` reports (g dp): by about 8e-7 of it from air at 1 bar (`AIR_CUSHION` 1e-6 kg/m^3 against ~1.2 kg/m^3), by all of it from a node with no gas of its
  own (F2). Conservation is not touched; the reported flow is the pressure flow, not the mass moved.
- **In a step that converged, the limiter withholds nothing that matters**: under 1e-13 kg from any cell over
  200 random networks x 1000 steps (most of it 1e-34 to 1e-22 kg, where a cell is asked for its last trace). T3
  says the limiter does nothing when nothing over-sends; this is the measure of how nearly that holds.

The phase split of a group of liquids that mix (over the real numbers; n i the moles of species i, c i the moles
of its saturated vapour the gas space holds, 0 for one that never boils; sm a softplus 1 % of the group wide):

| | Statement | Lean (`Split.`) | Java |
|---|---|---|---|
| P1 | **The unsmoothed root.** sum n i / (X + c i) = 1 has exactly one root X\* above every -c i, between n k - c k for the species k of least c and the group's moles less c k. With every species volatile it is above zero, liquid, exactly when sum n i / c i > 1. One species alone: X\* = n - c. | `root_unique`, `root_exists`, `saturated_iff`, `single_root` | (what `MixFluid.split` smooths) |
| P2 | **The smoothed liquid.** N = sm(X), where X is the one root of sum n i / sm(X + c i) = 1. No term is above 1 there (Java's Newton starts where the largest is 1). N holds all of what never boils, is no more than the group's moles, and is at or above the liquid of exact equilibrium. Where sm changes no term the equation is P1's; one species alone gives X = n - c, WaterAir's split. | `soft_unique`, `soft_exists`, `soft_terms`, `soft_holds`, `soft_le_total`, `soft_covers`, `softSum_exact`, `single_soft` | `MixFluid.split` |
| P3 | **A trace changes a trace.** With nd more of a species of capacity cd the root moves up from X to X', and the others' sum falls by the newcomer's term, at most nd / sm(X + cd): as nd goes to 0, X' goes to X. This is the limit, not a rate: how much liquid a trace moves per unit of itself is measured, not proven (below). | `soft_gap` | `MixFluid.split` |
| P4 | **The shares.** With N from P2 and less than the group's moles there is exactly one factor lam in (0, 1] at which the shares x i = n i / (N + lam c i) sum to 1. Then the liquid's parts sum to N, no species is more liquid than there is of it or less than none, and its vapour is lam x i times its saturation (Raoult's law, scaled). The whole split exists whatever the group holds. | `lam_unique`, `lam_exists`, `lam_pos`, `liquid_total`, `liquid_bounds`, `split_exists` | `MixFluid.split` |

What P2 to P4 ask of sm is that it is positive, never below its argument and rises no faster than it (`Smooth`):
the model's softplus is that (`soft_smooth`), and so is Java's, which is cut 30 widths either side of zero
(`softCode_smooth`). Existence and uniqueness of X also ask that sm is continuous and rises, which the model's does
(`soft_continuous`, `soft_strictMono`, `soft_low`) and Java's does but for steps of 1e-13 of the width at its two
cuts. That Java's Newton iterations reach these roots is not proven: `SplitShapeTest` checks the shares' bounds
and sums in doubles on random contents, that a trace of residue or of diesel moves the gasoline's liquid by at
most 400 times its own mass (35 seen; that bound is the test's, not a theorem's), and that the root takes at most
20 steps (10 seen).

The smoothing is not the exact equilibrium, and P3 is about continuity, not accuracy: a species with c i under the
width is held liquid in proportion to its amount even where exact equilibrium has it all vapour (1e-3 of the group
at c i a tenth of the width: 9e-4 of the group liquid against 3e-5). In the cases tried the error is at most about
the species' own amount, or the width's ln 2 at a dew point.

`FluidSpec/Limiter/Examples.lean` works small cases in exact fractions (checked at build time): an over-sending
transit node, an empty ring, a ring one node feeds, and the energy following its mass.

## What writing this down found in the Java

- **A pipe's return stream could be negative** (fixed). More than 30 bands above rest q- was taken as q+ - q, two
  rounded products, and came out a few 1e-16 kg/s either side of zero. Negative, it sends b's species out of a.
  F1's "never negative" failed in doubles; `streams` now returns exactly zero there.
- **The exchange sent liquid down at the wrong density** where an opening sees two layers (fixed). The density
  was the layers' weighted mean, but the weights are shares of the mass, so F4's volume balance needs
  1 / sum(w / rho): the mean is 2 % higher for water and gasoline in equal parts.

- **A first trace of a heavier species made 0.5 to 0.7 % of a superheated vapour liquid** (fixed). The liquid was
  the softplus of the unsmoothed root X\*. In a superheated vapour of gasoline alone that root is far below zero
  and its softplus nothing. But X\* cannot pass below -c i of any species that is present at all: with a species
  whose c i is under the smoothing's width, X\* sits near zero and its softplus is 0.69 % of the group. 1e-28 kg of
  residue (c = 0) in gasoline vapour at 400 to 600 K condensed 0.69 % of the gasoline and warmed the node 1 K;
  1e-28 kg of diesel did the same to 0.5 % at 360 K. P3 is the statement that failed, and could not be stated for
  that form at all. Smoothing every term (P2) is the fix; a first fix that smoothed only the non-volatiles' term
  passed its test and left the diesel case, which trying to state P3 for volatiles showed.
- **The factor lam was solved to 1e-15 of itself or of 1**, whichever was larger (fixed). Under a trace of liquid
  the shares depend on lam far below that: P4's sum came out 1 + 2e-6.
- **A mass rounding left below zero was a negative amount of moles** (fixed): negative shares, and where it
  outweighed its group a negative smoothing width and a share of -1e16. It counts as none now.

## What the theorems assume

- Of the moves (`Valid`): amounts are 0 or more, components are below the count per node, and sending cells are
  within the cells given. `Network.move` makes only such moves; `LimiterTap` checks it on every call in the tests.
- SLACK is 1 or more (it is 1 + 1e-15).
- T1 and T4 assume nothing.

## Exact numbers and doubles

The proofs are about exact arithmetic. In doubles:

- T1: a move subtracts and adds the same double, so what is lost is the rounding of each cell's running sum: about
  1e-16 of the cell's throughput per step. The Java tests check each run's totals at the end against the start.
- T2: a cell that sends all it has ends within rounding of zero, on either side: about 1e-16 of what passed through
  it. The scaling and silencing branches end on a check computed in doubles; the raising branch does not re-check
  (in exact arithmetic it cannot break the check; in doubles it can by rounding).
- S3 and S4 have margins of 10 % and 1 % of the mass, far above rounding.
- The comparison ran on x86-64, where Java and compiled Lean both do plain IEEE double operations in the same order.

## Not proven

- That Newton converges, or how fast. The tests are the evidence.
- That entropy never falls over a step.
- Anything about the Java outside `Limiter` except through the recorded calls. S1 to S4 are about the step as
  transcribed here, and these links to the Java are by reading, not cross-checked:
  - S1 and S2: each call starts from exactly what the last kept call left. (`Network.set` then `pack` returns the
    same doubles; a failed solve is undone by `restore` with the array it started from.)
  - S3 and S4: the formulas of `predict` and of `newton`'s damping loop.
  - T4: `finish` builds its moves with `move` from `flux`, the same fluxes the residual uses.

## Files

| | |
|---|---|
| `FluidSpec/Limiter/Impl.lean` | The limiter, generic in the number type. Lean core only. |
| `FluidSpec/Limiter/Check.lean` | `limitercheck`: runs it on doubles against the recorded calls. |
| `FluidSpec/Limiter/Proofs.lean` | T1 to T5. |
| `FluidSpec/Limiter/Examples.lean` | Worked cases in fractions. |
| `FluidSpec/Step.lean` | S1 to S4. |
| `FluidSpec/Flux.lean` | F1 to F6. |
| `FluidSpec/Split.lean` | P1 to P4. |
| `FluidSpec/Audit.lean` | The axioms each theorem rests on, for `check.sh`. |
