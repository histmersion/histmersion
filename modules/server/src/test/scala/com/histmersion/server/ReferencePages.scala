package com.histmersion
package server

import api.kernel.operation.{Command, Surface, Surfaces}
import cli.kernel.Shell
import config.settings.{Layers, ReferenceConf, RolesConfig}
import domain.automation.agents.{AgentDefinition, AgentRole}
import kernel.boundary.text.Show.shown
import operations.registry.{OperationReference, Tool}
import util.settings.{Catalogue, Roles, Setting}
import util.storage.{Content, Files, Key, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, WriterConfig}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.tapiropenapijsoniter.OpenApiJsoniter
import sttp.tapir.docs.openapi.OpenAPIDocsInterpreter

final case class ReferencePages(
    references: Vector[OperationReference],
    commands: Vector[Command],
    tools: Vector[Tool],
    settings: Catalogue,
    definitions: Vector[AgentDefinition[?]]
):
  import ReferencePages.*

  def blocks: Vector[Block] = Vector(
    Block(Key("cli.md"), name = "CLI REFERENCE", body = cli),
    Block(Key("rest-api.md"), name = "API INDEX", body = rest),
    Block(Key("mcp-tools.md"), name = "MCP REFERENCE", body = mcp),
    Block(Key("configuration.md"), name = "CONFIGURATION REFERENCE", body = configuration)
  )

  def openApi: String =
    val endpoints = references.sortBy(_.id.shown).flatMap(_.endpoint).toList
    val document = OpenAPIDocsInterpreter().toOpenAPI(endpoints, "Histmersion", "registry")
    val json = writeToString(document)(using OpenApiJsoniter.openapi_3_1.openAPICodec)
    pretty(sorted(readFromString[Json](json)))

  def cli: String =
    table(
      Vector("usage", "permission", "description"),
      orderedCommands
        .map(command =>
          Vector(
            code("histmersion " + Shell.usage(command).takeWhile(_ != '\n')),
            code(command.permission.shown),
            cell(command.summary.shown)
          )
        )
    ) + "\nGlobal options: `--server <url>`, `--json`, `--help`; automated caller options: " +
      "`--by-plugin`, `--by-workflow`, `--by-agent`, `--by-provider`, `--by-model`.\n\n" +
      table(
        Vector("command", "query argument", "required", "description"),
        orderedCommands
          .flatMap(command =>
            command.parameters
              .sortBy(_.name.shown)
              .map(parameter =>
                Vector(
                  code(command.words.map(_.shown).mkString(" ")),
                  code("--" + parameter.name.shown),
                  cell(parameter.presence.toString),
                  cell(parameter.about.fold("")(_.shown))
                )
              )
          )
      ) + exclusions(Surface.Cli)

  private def orderedCommands: Vector[Command] =
    commands.sortBy(command => (command.words.map(_.shown).mkString(" "), writeToString(command)))

  def rest: String =
    "[Download the OpenAPI description](openapi.json). The index uses the same endpoints as the server.\n\n" +
      table(
        Vector("operation", "method", "path", "permission", "description"),
        references
          .filter(_.surfaces.offered.contains(Surface.Rest))
          .sortBy(reference => (path(reference.command), reference.command.method.toString, reference.id.shown))
          .map(reference =>
            Vector(
              code(reference.id.shown),
              code(Command.sent(reference.command.method).method),
              code(path(reference.command)),
              code(reference.command.permission.shown),
              cell(reference.command.summary.shown)
            )
          )
      ) + exclusions(Surface.Rest)

  def mcp: String =
    table(
      Vector("tool", "permission", "arguments (* required)", "description"),
      tools.sortBy(_.name.shown).map { tool =>
        val schema = readFromString[Json](tool.inputSchema)
        val required = at(schema, "required").flatMap(_.asArray).toVector.flatten.flatMap(_.asString).toSet
        val arguments = at(schema, "properties").flatMap(_.asObject).toVector.flatMap(_.keys).sorted
        Vector(
          code(tool.name.shown),
          code(tool.permission.shown),
          arguments.map(name => code(name + (if required.contains(name) then "*" else ""))).mkString(", "),
          cell(tool.description)
        )
      }
    ) + exclusions(Surface.Mcp) + "\n### Bundled agent roles and tool grants\n\n" +
      "These definitions restrict embedded agents independently of the public MCP catalogue.\n\n" +
      table(
        Vector("definition", "role", "tools"),
        definitions
          .sortBy(_.name.shown)
          .map(definition =>
            Vector(
              code(definition.name.shown),
              code(definition.role.name.shown),
              definition.tools.map(_.shown).sorted.map(code).mkString(", ")
            )
          )
      ) + "\n" + table(
        Vector("role", "definitions"),
        AgentRole.values.toVector
          .sortBy(_.name.shown)
          .map(role =>
            Vector(
              code(role.name.shown),
              definitions.filter(_.role == role).map(_.name.shown).sorted.map(code).mkString(", ")
            )
          )
      )

  def configuration: String =
    table(
      Vector("key", "kind", "environment", "default", "change", "description"),
      settings.settings
        .sortBy(_.key.shown)
        .map(setting =>
          Vector(
            code(setting.key.shown),
            cell(setting.kind.toString),
            setting.variable.fold("")(variable => code(variable.shown)),
            setting.credential.fold(setting.default.fold("")(value => code(value.shown)))(credential =>
              cell(s"credential: ${credential.toString}")
            ),
            cell(setting.change.toString),
            cell(setting.doc.fold("")(_.shown))
          )
        )
    ) + "\n### Open configuration blocks\n\n" +
      table(Vector("prefix"), Catalogue.openBlocks.sortBy(_.shown).map(key => Vector(code(key.shown)))) +
      "\n### Default access roles\n\n" + table(
        Vector("role", "permissions"),
        settings.settings
          .filter(_.key.under(Setting.Key("histmersion.people.roles")) == Setting.Placement.Inside)
          .sortBy(_.key.shown)
          .map(setting => Vector(code(setting.key.leaf.shown), code(setting.default.fold("")(_.shown))))
      )

  def exclusions(surface: Surface): String =
    val excluded = references.filterNot(_.surfaces.offered.contains(surface)).sortBy(_.id.shown)
    "\n### Surface exclusions\n\n" +
      (if excluded.isEmpty then "Every declared operation is offered on this surface.\n"
       else
         table(
           Vector("operation", "reason"),
           excluded.map(reference =>
             Vector(
               code(reference.id.shown),
               reference.surfaces match
                 case Surfaces.All              => ""
                 case Surfaces.Only(_, because) => cell(because.shown)
             )
           )
         ))

object ReferencePages:
  def pretty(json: Json): String =
    writeToString(json, WriterConfig.withIndentionStep(2)).linesIterator.map(_.stripTrailing()).mkString("", "\n", "\n")

  def at(json: Json, keys: String*): Option[Json] =
    keys.foldLeft(Option(json))((found, key) => found.flatMap(_.asObject).flatMap(_(key)))

  def sorted(json: Json): Json = json match
    case Json.Obj(fields) =>
      Json.Obj(JsonObject(fields.fields.sortBy(_._1).map((name, value) => name -> sorted(value))))
    case Json.Arr(values) => Json.Arr(values.map(sorted))
    case other            => other

  final case class Block(page: Key, name: String, body: String):
    def begin: String = s"<!-- BEGIN $name (generated by tools/gen-reference-docs.sh — do not edit by hand) -->"
    def end: String = s"<!-- END $name -->"
    def rendered: String = begin + "\n\n" + body.stripTrailing + "\n\n" + end

    def replace(page: String): Either[String, String] =
      val lines = page.split("\n", -1).toVector
      val begins = lines.zipWithIndex.filter(_._1 == begin).map(_._2)
      val ends = lines.zipWithIndex.filter(_._1 == end).map(_._2)
      (begins, ends) match
        case (Vector(first), Vector(last)) if first < last =>
          Right((lines.take(first) ++ rendered.split("\n", -1) ++ lines.drop(last + 1)).mkString("\n"))
        case _ => Left(s"${this.page}: expected one ordered pair of $name markers")

    def check(page: String): Either[String, Unit] =
      replace(page).flatMap(fresh =>
        Either.cond(fresh == page, (), s"${this.page}: STALE; run tools/gen-reference-docs.sh")
      )

  def cell(text: String): String = text
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\\", "&#92;")
    .replace("|", "&#124;")
    .replace("`", "&#96;")
    .replace("[", "&#91;")
    .replace("]", "&#93;")
    .replace("*", "&#42;")
    .replace("_", "&#95;")
    .replace("\r\n", "\n")
    .replace("\r", "\n")
    .replace("\n", "<br>")

  def code(text: String): String = "<code>" + cell(text) + "</code>"

  def table(headings: Vector[String], rows: Vector[Vector[String]]): String =
    (Vector(headings, headings.map(_ => "---")) ++ rows).map(_.mkString("| ", " | ", " |")).mkString("", "\n", "\n")

  def path(command: Command): String = command.path
    .map(segment =>
      segment.role match
        case Command.Segment.Role.Fixed   => segment.text.shown
        case Command.Segment.Role.Capture => "{" + segment.text.shown + "}"
    )
    .mkString("/", "/", "")

  def current: ReferencePages =
    val text = LibraryOracleServer.bundled
    val composition = TestComposition(text, Vector.empty, TestComposition.owner).composition
    val settings = ReferenceConf.of(text).catalogue
    val layers = Layers
      .of(text, Layers.UserFile.none, Map.empty)
      .fold(problems => throw IllegalStateException(problems.toString), identity)
    val known =
      composition.references.map(reference => Roles.Permission.lift.carried(reference.command.permission)).toSet
    val _ = RolesConfig
      .roles(layers, settings, known)
      .fold(problems => throw IllegalStateException(problems.toString), identity)
    ReferencePages(
      composition.references,
      composition.listing.commands,
      composition.tools,
      settings,
      AgentDefinition.bundled
    )

  def run(root: Root, check: Boolean): Unit =
    val files = Files
      .existing(Location.CorpusFolder, root)
      .fold(problems => throw IllegalStateException(problems.toString), identity)
    val pages = current
    val prefix = Key("docs/user-guide/reference")
    val changes = pages.blocks.map { block =>
      val key = prefix / block.page
      val old = files.read(key).fold(problems => throw IllegalStateException(problems.toString), _.text)
      val fresh = block.replace(old).fold(problem => throw IllegalStateException(problem), identity)
      (key, old, fresh)
    } :+ (
      prefix / Key("openapi.json"),
      files.read(prefix / Key("openapi.json")).toOption.fold("")(_.text),
      pages.openApi
    )
    val stale = changes.filter((_, old, fresh) => old != fresh)
    if check then
      require(
        stale.isEmpty,
        "STALE reference pages: " + stale.map(_._1.shown).mkString(", ") + "; run tools/gen-reference-docs.sh"
      )
    else
      stale.foreach { (key, _, fresh) =>
        files.write(key, Content.utf8(fresh)).fold(problems => throw IllegalStateException(problems.toString), identity)
      }

  def repository(from: Root): Root =
    val files = Files
      .existing(Location.CorpusFolder, from)
      .fold(problems => throw IllegalStateException(problems.toString), identity)
    if files.exists(Key("docs/user-guide/reference/cli.md")) then from
    else
      val parent = from.parent
      require(parent != from, "no reference pages above the test working directory")
      repository(parent)
