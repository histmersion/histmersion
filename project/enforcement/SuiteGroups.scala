package histmersion.enforcement

import sbt.*
import sbt.Keys.*
import sbt.Def.join
import sbt.complete.DefaultParsers.*

object SuiteGroups {
  val testOnlyIn = inputKey[Unit]("Run testOnly with the given filter in one group of projects")

  private val rest: Seq[Part] = Architecture.parts.filterNot(part => Architecture.serverPartIds.contains(part.id))

  val groups: Seq[(String, Seq[String])] = Seq(
    "server-parts" -> Architecture.serverChain.map(_._1),
    "server" -> Seq(Architecture.serverRoot),
    "jvm" -> rest.filter(_.platform == Target.JVM).map(_.id),
    "js" -> rest.filter(_.platform == Target.JS).map(_.id)
  )

  private val groupParser = groups.map { case (name, _) => token(name) }.reduce(_ | _)

  private val arguments = (Space ~> groupParser) ~ (Space ~> NotSpace).*

  val settings: Seq[Setting[?]] = Seq(
    testOnlyIn := Def.inputTaskDyn {
      val (group, filter) = arguments.parsed
      val projects = groups.collectFirst { case (`group`, ids) => ids }.getOrElse(Seq.empty)
      val input = filter.map(" " + _).mkString
      Def.uncached(projects.map(id => (LocalProject(id) / Test / testOnly).toTask(input)).join.map(_ => ()))
    }.evaluated
  )
}
