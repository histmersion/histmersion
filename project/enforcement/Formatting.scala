package histmersion.enforcement

import org.scalafmt.sbt.ScalafmtPlugin.autoImport.*
import sbt.*
import sbt.Keys.*

object Formatting {
  val ruleId: String = "E-FORMAT"

  def checked(configuration: Configuration): Def.Initialize[Task[Unit]] = Def.task {
    val project = thisProject.value.id
    Def.uncached((configuration / scalafmtCheck).result.value.toEither match {
      case Right(_) => ()
      case Left(_)  =>
        throw new MessageOnlyException(
          s"[$ruleId] $project (${configuration.name}): a source is not formatted, or scalafmt cannot parse it; format it with scalafmt and write only syntax scalafmt reads (rewrite/enforcement.md §5.7)"
        )
    })
  }
}
