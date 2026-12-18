package com.histmersion
package util.jobs

import munit.FunSuite

final class JobKindsSuite extends FunSuite:
  private val listed = Job.Kinds.Unstoppable(Job.Kind("places-fetch"), Job.Kinds.Name("Download a gazetteer"))
  private def kinds: Job.Kinds[?] = new Job.Kinds(Vector.empty, Vector(listed))

  test("an unstoppable kind is registered by its name, without a control"):
    val entry =
      Job.Kinds.Entry(Job.Kind("places-fetch"), Job.Kinds.Name("Download a gazetteer"), Job.Kinds.Stoppable.No)
    assertEquals(kinds.named(Job.Kind("places-fetch")), entry)
    assertEquals(kinds.entries, Vector(entry))
    assertEquals(kinds.controlled, Vector.empty)

  test("an unregistered kind is named from its identifier and cannot be stopped"):
    assertEquals(
      kinds.named(Job.Kind("some-new_kind")),
      Job.Kinds.Entry(Job.Kind("some-new_kind"), Job.Kinds.Name("Some new kind"), Job.Kinds.Stoppable.No)
    )
    assertEquals(kinds.named(Job.Kind("")).name, Job.Kinds.Name(""))
