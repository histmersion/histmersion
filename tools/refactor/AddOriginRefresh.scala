//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.meta.*

object AddOriginRefresh:
  private val services = Set("SourceService", "BookmarkService", "NoteService", "ReadingService", "WritingService")
  private val signature =
    "def restored(origin: Id[Origin])(using Granted.SettingsWrite, Writes.Quiet): Either[Problems, Unit]"
  private val implementation = """private val restoredSite = AtomicReference(site)
    private def currentSite: Site = restoredSite.get()
    def restored(
        origin: Id[Origin]
    )(using granted: Granted.SettingsWrite, quiet: Writes.Quiet): Either[Problems, Unit] =
      quiet {
        val _ = restoredSite.updateAndGet((current: Site) => current.modify(_.origin).setTo(origin))
      }
    """

  def rewritten(source: String): String =
    add(
      source
        .replace(
          "(using Granted.SettingsWrite, quiet: Writes.Quiet)",
          "(using granted: Granted.SettingsWrite, quiet: Writes.Quiet)"
        )
        .replace(
          "restoredSite.updateAndGet(_.modify(_.origin).setTo(origin))",
          "restoredSite.updateAndGet((current: Site) => current.modify(_.origin).setTo(origin))"
        )
    )

  private def add(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val edits = tree.collect {
      case definition: Defn.Trait if services(definition.name.value) && !definition.templ.stats.exists {
            case method: Decl.Def => method.name.value == "restored"
            case _                => false
          } =>
        val at = definition.templ.stats.head.pos.start
        Vector((at, at, signature + "\n  "))
      case definition: Defn.Class
          if definition.templ.inits.exists(init => services(init.tpe.syntax)) &&
            !definition.templ.stats.exists {
              case value: Defn.Val => value.pats.exists(_.syntax == "restoredSite")
              case _               => false
            } =>
        val body = definition.templ.stats
        require(
          !body.exists(_.collect {
            case parameter: Term.Param if parameter.name.value == "site" => parameter
            case binding: Pat.Var if binding.name.value == "site"        => binding
          }.nonEmpty),
          "a method shadows the site constructor argument"
        )
        val replacements = body.flatMap(_.collect {
          case name @ Term.Name("site") if !name.parent.exists {
                case Term.Assign(left, _) if left eq name     => true
                case Term.Select(_, member) if member eq name => true
                case _                                        => false
              } =>
            (name.pos.start, name.pos.end, "currentSite")
        })
        (body.head.pos.start, body.head.pos.start, implementation) +: replacements
    }.flatten
    edits.sortBy(_._1).reverse.foldLeft(source) { case (text, (start, end, added)) =>
      text.substring(0, start) + added + text.substring(end)
    }

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/origin-refresh-fixture")
      val before = Files.readString(root.resolve("input.scala"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala"), UTF_8)
      require(rewritten(before) == expected)
      require(rewritten(expected) == expected)
      require(
        rewritten(expected.replace("using granted: Granted.SettingsWrite", "using Granted.SettingsWrite")) == expected
      )
      require(rewritten(expected.replace("(current: Site) => current.modify", "_.modify")) == expected)
      val shadowed = before.replace("def made =", "def made(site: Site) =")
      require(scala.util.Try(rewritten(shadowed)).isFailure)
      println("Origin refresh: fixture, shadow refusal and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"made instance origin refresh explicit in $file")
      }
