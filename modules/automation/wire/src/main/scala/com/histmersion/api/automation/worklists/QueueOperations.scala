package com.histmersion
package api.automation.worklists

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
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.{path, query, stringBodyUtf8AnyFormat, Codec, CodecFormat, EndpointIO}

sealed trait QueueOperations[I, O]

object QueueOperations extends Catalogue[QueueOperations], Rendered[QueueOperations]:
  case object ExportQueue extends QueueOperations[QueueImported.List, Markdown] with Requires[Permission.ResearchRead]
  case object ImportQueue
      extends QueueOperations[(QueueImported.List, QueueImport), QueueImported]
      with Requires[Permission.ResearchWrite]
  case object ListQueue
      extends QueueOperations[
        (
            QueueImported.List,
            Option[QueueItem.All],
            Option[QueueItem.Goal],
            Option[QueueItem.Job],
            Option[QueueItem.Limit],
            Option[QueueItem.Id]
        ),
        QueueItem.Listing
      ]
      with Requires[Permission.ResearchRead]
  case object AddItem
      extends QueueOperations[(QueueImported.List, QueueItem.Add), QueueItem]
      with Requires[Permission.ResearchWrite]
  case object PatchItem
      extends QueueOperations[(QueueItem.Id, QueueItem.Patch), QueueItem]
      with Requires[Permission.ResearchWrite]
  case object DeleteItem extends QueueOperations[QueueItem.Id, QueueItem] with Requires[Permission.ResearchWrite]

  def operations: Vector[Catalogue.Declared[QueueOperations, ?, ?]] =
    val patched: Catalogue.Declared[QueueOperations, ?, ?] = declare(PatchItem)
    val deleted: Catalogue.Declared[QueueOperations, ?, ?] = declare(DeleteItem)
    val exported: Catalogue.Declared[QueueOperations, ?, ?] = declare(ExportQueue)
    val imported: Catalogue.Declared[QueueOperations, ?, ?] = declare(ImportQueue)
    val listed: Catalogue.Declared[QueueOperations, ?, ?] = declare(ListQueue)
    val added: Catalogue.Declared[QueueOperations, ?, ?] = declare(AddItem)
    Vector(patched, deleted, exported, imported, listed, added)

  override def words[I, O](declared: QueueOperations[I, O]): Vector[Command.Word] = declared match
    case ListQueue                 => Vector(Command.Word("queue"), Command.Word("list"))
    case AddItem                   => Vector(Command.Word("queue"), Command.Word("add"))
    case PatchItem                 => Vector(Command.Word("queue"), Command.Word("done"))
    case DeleteItem                => Vector(Command.Word("queue"), Command.Word("rm"))
    case ExportQueue | ImportQueue => Command.Word.of(operation(declared).id)

  private type ProjectionText = ProjectionText.T
  private object ProjectionText extends Newtype[String, Pure]:
    private[QueueOperations] def of(text: String): ProjectionText = carry(text)

  private def name(text: String): Command.Parameter.Name = Command.Parameter.Name.lift.carried(ProjectionText.of(text))

  private def field(option: String, path: String): Projection.Field =
    Projection.Field(name(option), Vector(name(path)), Projection.Encoding.Text)

  override def projection[I, O](declared: QueueOperations[I, O]): Option[Projection] = declared match
    case AddItem =>
      Some(
        Projection(
          fields = Vector(
            field("text", "text"),
            field("topic", "topic"),
            field("status", "status"),
            field("reason", "reason"),
            field("goal", "goal"),
            field("job", "job")
          ),
          confirmation = None,
          job = None
        )
      )
    case PatchItem =>
      Some(
        Projection(
          fields = Vector(
            field("status", "status"),
            field("text", "text"),
            field("topic", "topic"),
            field("reason", "reason"),
            field("goal", "goal"),
            field("closed-by", "closedBy"),
            field("actor", "actor")
          ),
          confirmation = None,
          job = None
        )
      )
    case ExportQueue | ImportQueue | ListQueue | DeleteItem => None

  def markdown[I, O](declared: QueueOperations[I, O], asked: I, answer: O): Markdown = declared match
    case ExportQueue => answer
    case ImportQueue => answer.markdown
    case ListQueue   => QueueItem.Listing.markdown(answer)
    case AddItem     => QueueItem.added(answer)
    case PatchItem   => QueueItem.changed(answer)
    case DeleteItem  => QueueItem.removed(answer)

  private def fileSurfaces: Surfaces = Surfaces.Only(
    NonEmptyVector.one(Surface.Rest),
    Rationale(
      "the CLI reaches the queue files as a whole directory, as on master: export writes the meta folder and " +
        "queue import <dir> reads it back; " +
        "master exposes no MCP tool"
    )
  )

  private def text: EndpointIO.Body[String, Markdown] =
    stringBodyUtf8AnyFormat(summon[Codec[String, Markdown, CodecFormat.TextPlain]])

  private def list: Input[QueueImported.List] =
    Input.capture(path[QueueImported.List]("list").description("acquire, tasks or log"))

  private def item: Input[QueueItem.Id] =
    Input.capture(path[QueueItem.Id]("id").description("the item's number, on any of the three lists"))

  def operation[I, O](declared: QueueOperations[I, O]): Operation[I, O] = declared match
    case ExportQueue =>
      Operation(
        id = Operation.Id("queue_export"),
        summary = Operation.Summary(
          "the work list rendered as its meta file (ACQUIRE.md, TASKS.md or LOG.md), its notes as the file's prose"
        ),
        surfaces = fileSurfaces,
        exchange = Exchange.get(list.at("api", "queue").followedBy("export"), Output.body(text))
      )
    case ImportQueue =>
      Operation(
        id = Operation.Id("queue_import"),
        summary = Operation.Summary(
          "read a work list's meta file back: its items and prose blocks replace the list, or are added to it " +
            "when replace is false"
        ),
        surfaces = fileSurfaces,
        exchange = Exchange.post(
          Input
            .pair(list, Input.body(Operation.json[QueueImport]))
            .at("api", "queue")
            .followedBy("import"),
          Output.body(Operation.json[QueueImported])
        )
      )
    case ListQueue =>
      Operation(
        id = Operation.Id("queue_list"),
        summary = Operation.Summary(
          "a bookkeeping list (tasks or log; the acquisition list is acquire_list): its open items, or every item " +
            "with all=true; with goal, the items serving that research goal (its own or linked from it); with " +
            "job, the items that agent run or background job wrote or ticked off; each item with its goals. The log " +
            "is paged, and the tasks list too when limit or before is given: its newest entries, older ones with " +
            "before set to the answer's older"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .sextuple(
              list,
              Input.query(query[Option[QueueItem.All]]("all").description("include done items and prose blocks")),
              Input.query(query[Option[QueueItem.Goal]]("goal").description("only the items serving this goal")),
              Input.query(
                query[Option[QueueItem.Job]]("job").description("only the items this run or job wrote or ticked off")
              ),
              Input.query(query[Option[QueueItem.Limit]]("limit").description("how many entries a page holds")),
              Input.query(
                query[Option[QueueItem.Id]]("before").description("the entries older than this one")
              )
            )
            .at("api", "queue"),
          Output.body(Operation.json[QueueItem.Listing])
        )
      )
    case AddItem =>
      Operation(
        id = Operation.Id("queue_add"),
        summary = Operation.Summary(
          "add an item to the tasks or log list (the acquisition list is acquire_add) under an optional topic; a " +
            "log item given no topic joins today's entry (the UTC date); an item no caller names is the person's"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.pair(list, Input.body(Operation.json[QueueItem.Add])).at("api", "queue"),
          Output.body(Operation.json[QueueItem])
        )
      )
    case PatchItem =>
      Operation(
        id = Operation.Id("queue_patch"),
        summary = Operation.Summary(
          "change an item of any list: status (open|done|note; done keeps the first completion time), text, " +
            "topic, reason, goal (an empty one clears it), closedBy (the run that closed it), actor (person|agents)"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.patch(
          Input.pair(item.at("api", "queue", "items"), Input.body(Operation.json[QueueItem.Patch])),
          Output.body(Operation.json[QueueItem])
        )
      )
    case DeleteItem =>
      Operation(
        id = Operation.Id("queue_delete"),
        summary = Operation.Summary("remove an item of any list; the answer is the item as it was"),
        surfaces = Surfaces.All,
        exchange = Exchange.delete(item.at("api", "queue", "items"), Output.body(Operation.json[QueueItem]))
      )
