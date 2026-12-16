package com.histmersion
package api.data.exchange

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
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import kernel.boundary.json.NewtypeJson.given
import util.nonempty.NonEmptyVector

import sttp.tapir.{path, query, stringBodyUtf8AnyFormat, Codec, CodecFormat}

sealed trait MergeOperations[I, O]

object MergeOperations extends Catalogue[MergeOperations], Rendered[MergeOperations]:
  private given actions: Codec[String, MergeHistory.Action, CodecFormat.TextPlain] =
    Operation.word(MergeHistory.Action.values.toVector)

  case object Read extends MergeOperations[MergeHistory.Read, MergeHistory.View] with Requires[Permission.SettingsRead]
  case object Plan extends MergeOperations[Merge.Plan.Request, Merge.Plan] with Requires[Permission.SettingsRead]
  case object Import
      extends MergeOperations[Merge.Imported.Request, Merge.Imported]
      with Requires[Permission.SettingsWrite]
  case object Apply extends MergeOperations[Merge.Apply.Request, Merge.Apply] with Requires[Permission.SettingsWrite]
  case object Applied extends MergeOperations[JobInfo.Id, Merge.Apply] with Requires[Permission.SettingsRead]
  case object Session extends MergeOperations[Bundle.Digest, Merge.Session] with Requires[Permission.SettingsRead]
  case object Save
      extends MergeOperations[(Bundle.Digest, Merge.Session.Change), Merge.Session]
      with Requires[Permission.SettingsWrite]
  case object Resolutions
      extends MergeOperations[Merge.Resolution.Text, Merge.Resolution]
      with Requires[Permission.SettingsRead]
  case object List
      extends MergeOperations[Option[MergeHistory.Limit], Vector[MergeHistory.Info]]
      with Requires[Permission.SettingsRead]
  case object Show
      extends MergeOperations[MergeHistory.Reference, MergeHistory.Detail]
      with Requires[Permission.SettingsRead]
  case object Ledger
      extends MergeOperations[MergeHistory.Query, MergeHistory.Ledger]
      with Requires[Permission.SettingsRead]

  def operations: Vector[Catalogue.Declared[MergeOperations, ?, ?]] =
    val plan: Catalogue.Declared[MergeOperations, ?, ?] = declare(Plan)
    val session: Catalogue.Declared[MergeOperations, ?, ?] = declare(Session)
    val save: Catalogue.Declared[MergeOperations, ?, ?] = declare(Save)
    val resolutions: Catalogue.Declared[MergeOperations, ?, ?] = declare(Resolutions)
    val list: Catalogue.Declared[MergeOperations, ?, ?] = declare(List)
    val show: Catalogue.Declared[MergeOperations, ?, ?] = declare(Show)
    val ledger: Catalogue.Declared[MergeOperations, ?, ?] = declare(Ledger)
    val read: Catalogue.Declared[MergeOperations, ?, ?] = declare(Read)
    val imported: Catalogue.Declared[MergeOperations, ?, ?] = declare(Import)
    val apply: Catalogue.Declared[MergeOperations, ?, ?] = declare(Apply)
    val applied: Catalogue.Declared[MergeOperations, ?, ?] = declare(Applied)
    Vector(plan, session, save, resolutions, list, ledger, read, show, imported, apply, applied)

  override def words[I, O](declared: MergeOperations[I, O]): Vector[Command.Word] = declared match
    case Read        => Vector(Command.Word("merge"), Command.Word("read"))
    case Plan        => Vector(Command.Word("merge"), Command.Word("plan"))
    case Import      => Vector(Command.Word("merge"), Command.Word("import"))
    case Apply       => Vector(Command.Word("merge"), Command.Word("apply"))
    case Applied     => Vector(Command.Word("merge"), Command.Word("apply-status"))
    case Session     => Vector(Command.Word("merge"), Command.Word("session"))
    case Save        => Vector(Command.Word("merge"), Command.Word("session"), Command.Word("put"))
    case Resolutions => Vector(Command.Word("merge"), Command.Word("resolutions"))
    case List        => Vector(Command.Word("merge"), Command.Word("list"))
    case Show        => Vector(Command.Word("merge"), Command.Word("show"))
    case Ledger      => Vector(Command.Word("merge"), Command.Word("ledger"))

  override def projection[I, O](declared: MergeOperations[I, O]): Option[Projection] = declared match
    case Apply =>
      Some(
        Projection(
          argument = Some(Command.Parameter.Name("bundle")),
          fields = Vector(
            Projection.Field(
              Command.Parameter.Name("plan"),
              Vector(Command.Parameter.Name("planHash")),
              Projection.Encoding.Text
            ),
            Projection.Field(
              Command.Parameter.Name("resolutions"),
              Vector(Command.Parameter.Name("resolutionFile")),
              Projection.Encoding.TextFile
            ),
            Projection.Field(
              Command.Parameter.Name("resolve"),
              Vector(Command.Parameter.Name("resolve")),
              Projection.Encoding.Repeated
            ),
            Projection.Field(
              Command.Parameter.Name("editions"),
              Vector(Command.Parameter.Name("editions")),
              Projection.Encoding.Text
            )
          ),
          confirmation = Some(Projection.Prompt("Back up and apply this merge plan?")),
          job = Some(
            Projection.Job(
              command = words(Applied),
              id = Vector(Command.Parameter.Name("job")),
              state = Vector(Command.Parameter.Name("state")),
              pending = Vector(Command.Segment.Text("running")),
              done = Command.Segment.Text("done"),
              problems = Vector(Command.Parameter.Name("problems")),
              noWait = Command.Parameter.Name("no-wait")
            )
          )
        )
      )
    case Plan   => Some(planning(Command.Parameter.Name("all")))
    case Import => Some(planning(Command.Parameter.Name("dryRun")))
    case Session | Save | Resolutions | List | Show | Ledger | Read | Applied => None

  private def planning(switch: Command.Parameter.Name): Projection =
    Projection(
      argument = Some(Command.Parameter.Name("bundle")),
      switches = Vector(switch),
      fields = Vector(
        Projection.Field(
          Command.Parameter.Name("resolutions"),
          Vector(Command.Parameter.Name("resolutionFile")),
          Projection.Encoding.TextFile
        ),
        Projection.Field(
          Command.Parameter.Name("resolve"),
          Vector(Command.Parameter.Name("resolve")),
          Projection.Encoding.Repeated
        ),
        Projection.Field(
          Command.Parameter.Name("editions"),
          Vector(Command.Parameter.Name("editions")),
          Projection.Encoding.Text
        )
      ),
      verdict = Some(Vector(Command.Parameter.Name("ok"))),
      confirmation = None,
      job = None
    )

  def markdown[I, O](declared: MergeOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Import      => MergeMarkdown.imported(answer)
    case Apply       => Merge.Apply.markdown(answer)
    case Applied     => Merge.Apply.markdown(answer)
    case Read        => MergeMarkdown.read(answer)
    case Plan        => MergeMarkdown.plan(answer)
    case Session     => MergeMarkdown.session(answer)
    case Save        => MergeMarkdown.session(answer)
    case Resolutions => MergeMarkdown.resolution(answer)
    case List        => MergeMarkdown.list(answer)
    case Show        => MergeMarkdown.detail(answer)
    case Ledger      => MergeMarkdown.ledger(answer)

  def operation[I, O](declared: MergeOperations[I, O]): Operation[I, O] = declared match
    case Apply =>
      Operation(
        Operation.Id("merge_apply"),
        Operation.Summary(
          "apply the expected merge plan after a backup; refuse stale plans or unresolved questions; one apply runs at a time"
        ),
        Surfaces.All,
        Exchange.post(
          Input.body(Operation.json[Merge.Apply.Request]).at("api", "merge", "apply"),
          Output.body(Operation.json[Merge.Apply])
        )
      )
    case Applied =>
      Operation(
        Operation.Id("merge_apply_status"),
        Operation.Summary("follow a merge apply job, including interruption and failure"),
        Surfaces.All,
        Exchange.get(
          Input.capture(path[JobInfo.Id]("job")).at("api", "merge", "apply"),
          Output.body(Operation.json[Merge.Apply])
        )
      )
    case Import =>
      Operation(
        Operation.Id("bundle_import"),
        Operation.Summary(
          "import a kept bundle or a base64 archive; dryRun leaves owner rows, originals and history unchanged"
        ),
        Surfaces.All,
        Exchange.post(
          Input.body(Operation.json[Merge.Imported.Request]).at("api", "merge", "import"),
          Output.body(Operation.json[Merge.Imported])
        )
      )
    case Read =>
      Operation(
        Operation.Id("merges"),
        Operation.Summary("read merge histories by action: list, show or ledger"),
        Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Mcp),
          Rationale("preserve master's read-only merges tool over the shared history services")
        ),
        Exchange.get(
          Input
            .quadruple(
              Input.query(query[Option[MergeHistory.Action]]("action")),
              Input.query(query[Option[MergeHistory.Reference]]("id")),
              Input.query(query[Option[MergeHistory.Reference]]("uid")),
              Input.query(query[Option[MergeHistory.Limit]]("limit"))
            )
            .map(value => MergeHistory.Read(value._1, id = value._2, uid = value._3, value._4))(value =>
              (value.action, value.id, value.uid, value.limit)
            )
            .at("api", "merges", "read"),
          Output.body(Operation.json[MergeHistory.View])
        )
      )
    case Plan =>
      Operation(
        Operation.Id("merge_plan"),
        Operation.Summary("plan a kept bundle without writing"),
        Surfaces.All,
        Exchange.post(
          Input.body(Operation.json[Merge.Plan.Request]).at("api", "merge", "plan"),
          Output.body(Operation.json[Merge.Plan])
        )
      )
    case Session =>
      Operation(
        Operation.Id("merge_session"),
        Operation.Summary("read a bundle's saved resolutions"),
        Surfaces.All,
        Exchange.get(
          Input.capture(path[Bundle.Digest]("bundle")).at("api", "merge", "sessions"),
          Output.body(Operation.json[Merge.Session])
        )
      )
    case Save =>
      Operation(
        Operation.Id("merge_session_put"),
        Operation.Summary("save resolutions if the session revision still matches"),
        human,
        Exchange.put(
          Input
            .pair(Input.capture(path[Bundle.Digest]("bundle")), Input.body(Operation.json[Merge.Session.Change]))
            .at("api", "merge", "sessions"),
          Output.body(Operation.json[Merge.Session])
        )
      )
    case Resolutions =>
      Operation(
        Operation.Id("merge_resolutions"),
        Operation.Summary("parse a YAML resolution file"),
        Surfaces.All,
        Exchange.post(
          Input
            .body(stringBodyUtf8AnyFormat(summon[Codec[String, Merge.Resolution.Text, CodecFormat.TextPlain]]))
            .at("api", "merge", "resolutions"),
          Output.body(Operation.json[Merge.Resolution])
        )
      )
    case List =>
      Operation(
        Operation.Id("merge_list"),
        Operation.Summary("list merge history, newest first"),
        human,
        Exchange.get(
          Input.query(query[Option[MergeHistory.Limit]]("limit")).at("api", "merges"),
          Output.body(
            Operation.json[Vector[MergeHistory.Info]](using
              MergeHistory.Info.listingJson,
              MergeHistory.Info.listingSchema
            )
          )
        )
      )
    case Show =>
      Operation(
        Operation.Id("merge_show"),
        Operation.Summary("show a merge by unique id prefix"),
        human,
        Exchange.get(
          Input.capture(path[MergeHistory.Reference]("id")).at("api", "merges"),
          Output.body(Operation.json[MergeHistory.Detail])
        )
      )
    case Ledger =>
      Operation(
        Operation.Id("merge_ledger"),
        Operation.Summary("read the merge ledger by UID, source key or merge"),
        human,
        Exchange.get(
          Input
            .triple(
              Input.query(query[Option[MergeHistory.Reference]]("uid")),
              Input.query(query[Option[MergeHistory.Reference]]("merge")),
              Input.query(query[Option[MergeHistory.Limit]]("limit"))
            )
            .map(value => MergeHistory.Query(uid = value._1, merge = value._2, value._3))(value =>
              (value.uid, value.merge, value.limit)
            )
            .at("api", "merges", "ledger"),
          Output.body(Operation.json[MergeHistory.Ledger])
        )
      )

  private def human: Surfaces = Surfaces.Only(
    NonEmptyVector.of(Surface.Rest, Surface.Cli),
    Rationale("MCP uses the read-only merges tool; saving a session is a human action")
  )
