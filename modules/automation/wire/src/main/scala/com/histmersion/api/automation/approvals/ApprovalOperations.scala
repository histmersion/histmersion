package com.histmersion
package api.automation.approvals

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
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given

import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.{path, query}

sealed trait ApprovalOperations[I, O]

object ApprovalOperations extends Catalogue[ApprovalOperations], Rendered[ApprovalOperations]:
  private type Name = Name.T
  private object Name extends Newtype[String, Pure]:
    private[ApprovalOperations] def of(text: String): Name = carry(text)
  private def name(text: String): Command.Parameter.Name = Command.Parameter.Name.lift.carried(Name.of(text))

  override def projection[I, O](declared: ApprovalOperations[I, O]): Option[Projection] = declared match
    case Decide =>
      Some(
        Projection(
          fields = Vector(Projection.Field(name("note"), Vector(name("note")), Projection.Encoding.Text)),
          confirmation = None,
          job = None
        )
      )
    case DecideAll =>
      Some(
        Projection(
          fields = Vector(
            Projection.Field(name("decision"), Vector(name("decision")), Projection.Encoding.Text),
            Projection.Field(name("kind"), Vector(name("kind")), Projection.Encoding.Text),
            Projection.Field(name("subject"), Vector(name("subject")), Projection.Encoding.Text),
            Projection.Field(name("ids"), Vector(name("ids")), Projection.Encoding.Json),
            Projection.Field(name("note"), Vector(name("note")), Projection.Encoding.Text),
            Projection.Field(name("dry-run"), Vector(name("dryRun")), Projection.Encoding.Json),
            Projection.Field(name("limit"), Vector(name("limit")), Projection.Encoding.Json)
          ),
          confirmation = None,
          job = None
        )
      )
    case ListApprovals | Digest => None
  case object ListApprovals
      extends ApprovalOperations[Approval.Query, Approval.Page]
      with Requires[Permission.ResearchRead]
  case object Decide
      extends ApprovalOperations[(Approval.Id, Approval.Word, Approval.Decision), Approval]
      with Requires[Permission.ResearchWrite]
  case object Digest extends ApprovalOperations[Unit, Approval.Digest] with Requires[Permission.ResearchRead]
  case object DecideAll
      extends ApprovalOperations[Approval.Bulk, Approval.BulkResult]
      with Requires[Permission.ResearchWrite]

  def operations: Vector[Catalogue.Declared[ApprovalOperations, ?, ?]] =
    val list: Catalogue.Declared[ApprovalOperations, ?, ?] = declare(ListApprovals)
    val decide: Catalogue.Declared[ApprovalOperations, ?, ?] = declare(Decide)
    val digest: Catalogue.Declared[ApprovalOperations, ?, ?] = declare(Digest)
    val all: Catalogue.Declared[ApprovalOperations, ?, ?] = declare(DecideAll)
    Vector(list, decide, digest, all)

  override def words[I, O](declared: ApprovalOperations[I, O]): Vector[Command.Word] = declared match
    case ListApprovals => Vector(Command.Word("agent"), Command.Word("approvals"))
    case Decide        => Vector(Command.Word("agent"), Command.Word("decide"))
    case Digest        => Vector(Command.Word("agent"), Command.Word("digest"))
    case DecideAll     => Vector(Command.Word("agent"), Command.Word("decide-all"))

  def markdown[I, O](declared: ApprovalOperations[I, O], asked: I, answer: O): Markdown = declared match
    case ListApprovals => Approval.markdown(answer)
    case Decide        => Approval.markdown(answer)
    case Digest        => Approval.markdown(answer)
    case DecideAll     => Approval.markdown(answer)

  private def filters: Input[Approval.Query] = Input
    .pair(
      Input.triple(
        Input.query(
          query[Option[Approval.Word]]("state").validateOption(Approval.Word.states).default(Some(Approval.Word.open))
        ),
        Input.query(query[Option[Approval.Word]]("kind")),
        Input.query(query[Option[Approval.Word]]("subject"))
      ),
      Input.pair(
        Input.triple(
          Input.query(query[Option[Approval.Word]]("goal")),
          Input.query(query[Option[Approval.Word]]("decidedBy")),
          Input.query(query[Option[Approval.Count]]("limit").validateOption(Approval.Count.positive))
        ),
        Input.pair(Input.query(query[Option[Approval.Id]]("before")), Input.query(query[Option[Approval.Id]]("upTo")))
      )
    )
    .map { case ((state, kind, subject), ((goal, by, limit), (before, upTo))) =>
      Approval.Query(
        state = state,
        kind = kind,
        subject = subject,
        goal = goal,
        decidedBy = by,
        limit = limit,
        before = before,
        upTo = upTo
      )
    }(q => ((q.state, q.kind, q.subject), ((q.goal, q.decidedBy, q.limit), (q.before, q.upTo))))

  def operation[I, O](declared: ApprovalOperations[I, O]): Operation[I, O] = declared match
    case ListApprovals =>
      Operation(
        id = Operation.Id("list_approvals"),
        summary = Operation.Summary("changes proposed by agent runs, newest first, with cursors and facets"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(filters.at("api", "agents", "approvals"), Output.body(Operation.json[Approval.Page]))
      )
    case Decide =>
      Operation(
        id = Operation.Id("decide_approval"),
        summary = Operation.Summary("approve or reject an open proposal once; an effect failure is final"),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.triple(
            Input.capture(path[Approval.Id]("id")).at("api", "agents", "approvals"),
            Input.capture(path[Approval.Word]("decision").validate(Approval.Word.decisions)),
            Input.body(Operation.json[Approval.Decision])
          ),
          Output.body(Operation.json[Approval])
        )
      )
    case Digest =>
      Operation(
        id = Operation.Id("approval_digest"),
        summary = Operation.Summary("open approvals grouped by kind and deciding actor"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.empty.at("api", "agents", "approvals", "digest"),
          Output.body(Operation.json[Approval.Digest])
        )
      )
    case DecideAll =>
      Operation(
        id = Operation.Id("decide_approvals"),
        summary = Operation.Summary("decide matching open approvals oldest first, or preview without effects"),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.body(Operation.json[Approval.Bulk]).at("api", "agents", "approvals", "decide"),
          Output.body(Operation.json[Approval.BulkResult])
        )
      )
