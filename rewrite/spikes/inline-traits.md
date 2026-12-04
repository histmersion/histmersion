# Spike: inline traits for the newtype base (M0, #138, `kernel.md` §1)

Run on 2026-12-04, Scala 3.10.2-RC2. Sources: branch `m0-spikes`, `spikes/inline-trait/`.

- `inline trait Newtype[A]` fails without a flag ("Inline traits are experimental and must be enabled"), also with
  `-experimental`; it compiles with **`-language:experimental.inlineTraits`**, also together with capture checking.
- The protected `unwrap` stays protected: calling `Title.unwrap(title)` from another package fails with E173
  "protected method unwrap can only be accessed from trait Newtype … or one of its subclasses".
- What it changes in the bytecode: the companion gets specialised copies of the members (`unwrap(String)`,
  `wrap(String)` besides the bridges); **the given `CanEqual[T, T]` is still one lazy val per companion**, so the goal
  stated in `kernel.md` ("removes the companion's per-instance givens") is not met. The companion of a top-level
  `object Title extends Newtype[String]` in a file with a top-level `type Title = Title.T` was emitted as
  `Probe$package$Title$`, i.e. its binary name changed.

## Decision for the plan

**Not adopted.** It needs another experimental language flag, does not remove the per-companion givens, and changes
binary names (native-image metadata and stack traces). `kernel.md`'s "nothing else depends on the choice" holds; #138
can be closed with this note or kept for a later compiler release.
