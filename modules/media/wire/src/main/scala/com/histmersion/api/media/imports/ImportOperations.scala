package com.histmersion
package api.media.imports

import api.jobs.JobInfo
import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Projection,
  Rendered,
  Requires,
  Surfaces
}
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

sealed trait ImportOperations[I, O]

object ImportOperations extends Catalogue[ImportOperations], Rendered[ImportOperations]:
  case object Providers
      extends ImportOperations[Unit, Vector[MediaImport.ProviderInfo]]
      with Requires[Permission.MediaRead]
  case object Run extends ImportOperations[MediaImport.Request, MediaImport.Report] with Requires[Permission.MediaWrite]
  case object Start extends ImportOperations[MediaImport.Request, JobInfo] with Requires[Permission.MediaWrite]

  def operations: Vector[Catalogue.Declared[ImportOperations, ?, ?]] =
    val providers: Catalogue.Declared[ImportOperations, ?, ?] = declare(Providers)
    val run: Catalogue.Declared[ImportOperations, ?, ?] = declare(Run)
    val start: Catalogue.Declared[ImportOperations, ?, ?] = declare(Start)
    Vector(providers, run, start)

  override def words[I, O](declared: ImportOperations[I, O]): Vector[Command.Word] = declared match
    case Providers => Vector(Command.Word("media"), Command.Word("providers"))
    case Run       => Vector(Command.Word("media"), Command.Word("import"))
    case Start     => Vector(Command.Word("media"), Command.Word("import-job"))

  override def projection[I, O](declared: ImportOperations[I, O]): Option[Projection] = declared match
    case Providers | Start => None
    case Run               =>
      Some(
        Projection(
          argument = Some(Command.Parameter.Name("provider")),
          switches = Vector(
            Command.Parameter.Name("apply"),
            Command.Parameter.Name("dry-run"),
            Command.Parameter.Name("follow"),
            Command.Parameter.Name("refresh")
          ),
          fields = Vector(
            Projection.Field(
              Command.Parameter.Name("limit"),
              Vector(Command.Parameter.Name("limit")),
              Projection.Encoding.Json
            ),
            Projection.Field(
              Command.Parameter.Name("place"),
              Vector(Command.Parameter.Name("place")),
              Projection.Encoding.Trimmed
            ),
            Projection.Field(
              Command.Parameter.Name("event"),
              Vector(Command.Parameter.Name("event")),
              Projection.Encoding.Trimmed
            ),
            Projection.Field(
              Command.Parameter.Name("refresh"),
              Vector(Command.Parameter.Name("refresh")),
              Projection.Encoding.Json
            ),
            Projection.Field(
              Command.Parameter.Name("dry-run"),
              Vector(Command.Parameter.Name("dryRun")),
              Projection.Encoding.Json
            )
          ),
          confirmation = None,
          job = None,
          action = Some(
            Projection.Action(
              apply = Command.Parameter.Name("apply"),
              preview = Command.Parameter.Name("dryRun"),
              target = words(Start),
              follow = Command.Parameter.Name("follow"),
              mode = Projection.Action.Mode.Apply,
              following = Projection.Action.Following.Automatic
            )
          )
        )
      )

  def markdown[I, O](declared: ImportOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Providers => MediaImport.providersMarkdown(answer)
    case Run       => MediaImport.markdown(answer)
    case Start => Markdown.lines(Vector(s"media import job `${answer.id.shown}` started (`histmersion jobs` lists it)"))

  private def request: Input[MediaImport.Request] =
    Input.body(Operation.json[MediaImport.Request]).at("api", "media", "import")

  def operation[I, O](declared: ImportOperations[I, O]): Operation[I, O] = declared match
    case Providers =>
      Operation(
        Operation.Id("media_providers"),
        Operation.Summary(
          "list registered media collections and their host licence policies, and every collection with stored checks whose plugin is not installed"
        ),
        Surfaces.All,
        Exchange.get(
          Input.empty.at("api", "media", "providers"),
          Output.body(
            Operation.json[Vector[MediaImport.ProviderInfo]](using
              summon[KindlingsJsonValueCodec[Vector[MediaImport.ProviderInfo]]],
              summon[KindlingsSchema[Vector[MediaImport.ProviderInfo]]]
            )
          )
        )
      )
    case Run =>
      Operation(
        Operation.Id("media_import"),
        Operation.Summary("preview an import or apply one place or event; bulk applies require a job"),
        Surfaces.All,
        Exchange.post(request, Output.body(Operation.json[MediaImport.Report]))
      )
    case Start =>
      Operation(
        Operation.Id("media_import_job"),
        Operation.Summary("start a media import job; dry runs answer synchronously through media_import"),
        Surfaces.All,
        Exchange.post(request.followedBy("job"), JobInfo.started)
      )
