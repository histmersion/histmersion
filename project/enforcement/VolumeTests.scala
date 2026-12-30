package histmersion.enforcement

import sbt.*
import sbt.Keys.*

object VolumeTests {
  val heap: String = "-Xmx512m"

  def volume(test: TestDefinition): Boolean = test.name.endsWith("VolumeSuite")

  private def small(policy: Tests.TestRunPolicy): Tests.TestRunPolicy = policy match {
    case Tests.SubProcess(options) =>
      Tests.SubProcess(options.withRunJVMOptions(options.runJVMOptions.filterNot(_.startsWith("-Xmx")) :+ heap))
    case other => other
  }

  val settings: Seq[Setting[?]] = Seq(
    Test / testGrouping := {
      val groups = (Test / testGrouping).value
      Def.uncached(groups.flatMap { group =>
        val (volumes, rest) = group.tests.partition(volume)
        (if rest.isEmpty then Nil else Seq(Tests.Group(group.name, rest, group.runPolicy))) ++
          volumes.map(test => Tests.Group(test.name, Seq(test), small(group.runPolicy)))
      })
    }
  )
}
