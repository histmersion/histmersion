package com.histmersion
package domain.library.acquisition

import domain.kernel.creator.Creator

import munit.FunSuite

final class QueuedBySuite extends FunSuite:
  test("an unattributed request queues an item by hand on the surface it came by"):
    Creator.Surface.values.foreach { surface =>
      assertEquals(
        Worklist.queuedBy(Creator.Unattributed(surface)),
        Creator.Manual(Creator.Part.Known(surface)): Creator
      )
    }

  test("a named creator is kept"):
    val named = Vector[Creator](
      Creator.Manual(Creator.Part.Known(Creator.Surface.Cli)),
      Creator.Manual(Creator.Part.Unrecorded),
      Creator.Automated(
        Creator.Part.Known(Creator.Plugin("library")),
        Creator.Part.Known(Creator.Workflow("acquisition-sweep")),
        Creator.Part.Known(Creator.Agent.Code),
        Creator.Part.Known(Creator.Surface.Rest)
      ),
      Creator.Unknown(None)
    )
    named.foreach(creator => assertEquals(Worklist.queuedBy(creator), creator))
