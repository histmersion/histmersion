package com.histmersion
package api.automation.goals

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

sealed trait GoalOperations[I, O]

object GoalOperations extends Catalogue[GoalOperations], Rendered[GoalOperations]:
  case object ExportGoals extends GoalOperations[Unit, Markdown] with Requires[Permission.ResearchRead]
  case object ListGoals
      extends GoalOperations[(Option[Goal.Status], Option[Goal.Count], Option[Goal.Count]), Goal.List]
      with Requires[Permission.ResearchRead]
  case object Board extends GoalOperations[Unit, Goal.Board] with Requires[Permission.ResearchRead]
  case object GetGoal extends GoalOperations[Goal.Slug, Goal] with Requires[Permission.ResearchRead]
  case object ViewGoal extends GoalOperations[Goal.Slug, Goal.View] with Requires[Permission.ResearchRead]
  case object PutGoal extends GoalOperations[(Goal.Slug, Goal.Put), Goal] with Requires[Permission.ResearchWrite]
  case object PatchGoal extends GoalOperations[(Goal.Slug, Goal.Patch), Goal] with Requires[Permission.ResearchWrite]
  case object DeleteGoal extends GoalOperations[Goal.Slug, Goal.Deleted] with Requires[Permission.ResearchWrite]
  case object RenameGoal
      extends GoalOperations[(Goal.Slug, Goal.Rename), Goal.Renamed]
      with Requires[Permission.ResearchWrite]
  case object LinkGoal
      extends GoalOperations[(Goal.Slug, Goal.LinkAdd), Goal.Link]
      with Requires[Permission.ResearchWrite]
  case object UnlinkGoal
      extends GoalOperations[(Goal.Slug, Kind, Goal.Link.Ref), Goal.Link.Removed]
      with Requires[Permission.ResearchWrite]

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]

  def operations: Vector[Catalogue.Declared[GoalOperations, ?, ?]] =
    val exported: Catalogue.Declared[GoalOperations, ?, ?] = declare(ExportGoals)
    val listed: Catalogue.Declared[GoalOperations, ?, ?] = declare(ListGoals)
    val board: Catalogue.Declared[GoalOperations, ?, ?] = declare(Board)
    val got: Catalogue.Declared[GoalOperations, ?, ?] = declare(GetGoal)
    val viewed: Catalogue.Declared[GoalOperations, ?, ?] = declare(ViewGoal)
    val put: Catalogue.Declared[GoalOperations, ?, ?] = declare(PutGoal)
    val patched: Catalogue.Declared[GoalOperations, ?, ?] = declare(PatchGoal)
    val deleted: Catalogue.Declared[GoalOperations, ?, ?] = declare(DeleteGoal)
    val renamed: Catalogue.Declared[GoalOperations, ?, ?] = declare(RenameGoal)
    val linked: Catalogue.Declared[GoalOperations, ?, ?] = declare(LinkGoal)
    val unlinked: Catalogue.Declared[GoalOperations, ?, ?] = declare(UnlinkGoal)
    Vector(exported, listed, board, viewed, renamed, linked, unlinked, got, put, patched, deleted)

  override def words[I, O](declared: GoalOperations[I, O]): Vector[Command.Word] = declared match
    case ExportGoals => Command.Word.of(operation(declared).id)
    case ListGoals   => Vector(Command.Word("goals"), Command.Word("list"))
    case Board       => Vector(Command.Word("goals"), Command.Word("board"))
    case GetGoal     => Vector(Command.Word("goals"), Command.Word("show"))
    case ViewGoal    => Vector(Command.Word("goals"), Command.Word("get"))
    case PutGoal     => Vector(Command.Word("goals"), Command.Word("put"))
    case PatchGoal   => Vector(Command.Word("goals"), Command.Word("update"))
    case DeleteGoal  => Vector(Command.Word("goals"), Command.Word("delete"))
    case RenameGoal  => Vector(Command.Word("goals"), Command.Word("rename"))
    case LinkGoal    => Vector(Command.Word("goals"), Command.Word("link"))
    case UnlinkGoal  => Vector(Command.Word("goals"), Command.Word("unlink"))

  private type ProjectionText = ProjectionText.T
  private object ProjectionText extends Newtype[String, Pure]:
    private[GoalOperations] def of(text: String): ProjectionText = carry(text)

  private def name(text: String): Command.Parameter.Name = Command.Parameter.Name.lift.carried(ProjectionText.of(text))

  private def field(option: String, path: String, encoding: Projection.Encoding): Projection.Field =
    Projection.Field(name(option), Vector(name(path)), encoding)

  override def projection[I, O](declared: GoalOperations[I, O]): Option[Projection] = declared match
    case PatchGoal =>
      Some(
        Projection(
          fields = Vector(
            field("title", "title", Projection.Encoding.Text),
            field("status", "status", Projection.Encoding.Text),
            field("notes", "notes", Projection.Encoding.Text),
            field("budget-usd", "budgetUsd", Projection.Encoding.Json),
            field("from", "periodStart", Projection.Encoding.Json),
            field("to", "periodEnd", Projection.Encoding.Json)
          ),
          confirmation = None,
          job = None
        )
      )
    case LinkGoal =>
      Some(
        Projection(
          fields = Vector(
            field("kind", "kind", Projection.Encoding.Text),
            field("ref", "ref", Projection.Encoding.Text),
            field("note", "note", Projection.Encoding.Text)
          ),
          confirmation = None,
          job = None
        )
      )
    case RenameGoal =>
      Some(Projection(fields = Vector(field("to", "to", Projection.Encoding.Text)), confirmation = None, job = None))
    case ExportGoals | ListGoals | Board | GetGoal | ViewGoal | PutGoal | DeleteGoal | UnlinkGoal => None

  def markdown[I, O](declared: GoalOperations[I, O], asked: I, answer: O): Markdown = declared match
    case ExportGoals => answer
    case ListGoals   => Goal.List.markdown(answer)
    case Board       => Goal.Board.markdown(answer)
    case GetGoal     => answer.markdown
    case ViewGoal    => Goal.View.markdown(answer)
    case PutGoal     => answer.markdown
    case PatchGoal   => answer.markdown
    case DeleteGoal  => Goal.Deleted.markdown(answer)
    case RenameGoal  => Goal.Renamed.markdown(answer)
    case LinkGoal    => Goal.Link.markdown(answer)
    case UnlinkGoal  => Goal.Link.Removed.markdown(answer)

  private def text: EndpointIO.Body[String, Markdown] =
    stringBodyUtf8AnyFormat(summon[Codec[String, Markdown, CodecFormat.TextPlain]])

  private def slug: Input[Goal.Slug] =
    Input.capture(path[Goal.Slug]("slug").description("the goal's slug, or an old slug it was renamed from"))

  private def writable(reason: Rationale): Surfaces =
    Surfaces.Only(NonEmptyVector.of(Surface.Rest, Surface.Cli), reason)

  def operation[I, O](declared: GoalOperations[I, O]): Operation[I, O] = declared match
    case ExportGoals =>
      Operation(
        id = Operation.Id("goals_export"),
        summary = Operation.Summary(
          "every goal rendered as the meta file GOALS.md: the tree, the summary, the links with their titles " +
            "and the approved plans; an export only, never read back"
        ),
        surfaces = Surfaces.Only(
          NonEmptyVector.one(Surface.Rest),
          Rationale(
            "the CLI writes GOALS.md through export's meta folder, as master's queue export did; " +
              "master exposes no MCP tool"
          )
        ),
        exchange = Exchange.get(Input.empty.at("api", "export", "goals"), Output.body(text))
      )
    case ListGoals =>
      Operation(
        id = Operation.Id("goals"),
        summary = Operation.Summary(
          "the research goals, the project's research programs and topics, by slug: of one status " +
            "(planned|seeding|compiled|reviewed|done) when given, a page at a time"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .triple(
              Input.query(query[Option[Goal.Status]]("status").description("planned|seeding|compiled|reviewed|done")),
              Input.query(query[Option[Goal.Count]]("limit").description("how many goals to return")),
              Input.query(query[Option[Goal.Count]]("offset").description("how many goals to skip"))
            )
            .at("api", "goals"),
          Output.body(Operation.json[Goal.List])
        )
      )
    case Board =>
      Operation(
        id = Operation.Id("goal_board"),
        summary = Operation.Summary(
          "every research goal on one board: a lane per top-level goal holding it and its sub-goals by status " +
            "(planned|seeding|compiled|reviewed|done), each with its articles reviewed of linked (and with its " +
            "sub-goals), its focus, the agent runs working for it now and the articles linked to it recently"
        ),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale(
            "a view for a person (owner decision KQ6, issue 475); an agent reads the same goals through `goals` " +
              "and `goal_view`"
          )
        ),
        exchange = Exchange.get(Input.empty.at("api", "goal-board"), Output.body(Operation.json[Goal.Board]))
      )
    case GetGoal =>
      Operation(
        id = Operation.Id("goal"),
        summary = Operation.Summary("one research goal's record; an old slug answers as the goal it was renamed to"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(slug.at("api", "goals"), Output.body(Operation.json[Goal]))
      )
    case ViewGoal =>
      Operation(
        id = Operation.Id("goal_view"),
        summary = Operation.Summary(
          "one research goal with its sub-goals, its links (sources, articles, queries, queue items) with what " +
            "each names, its run cap and its approved plan"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(slug.at("api", "goals").followedBy("view"), Output.body(Operation.json[Goal.View]))
      )
    case PutGoal =>
      Operation(
        id = Operation.Id("put_goal"),
        summary = Operation.Summary(
          "create or replace a research goal: slug (kebab-case id), title, status " +
            "(planned|seeding|compiled|reviewed|done), notes (progress), tags, regions, period, parent"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.put(
          Input.pair(slug.at("api", "goals"), Input.body(Operation.json[Goal.Put])),
          Output.body(Operation.json[Goal])
        )
      )
    case PatchGoal =>
      Operation(
        id = Operation.Id("patch_goal"),
        summary = Operation.Summary(
          "update specific fields of a goal without replacing the whole row; a period bound given alone " +
            "replaces that bound, a run cap of 0 or less clears it"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.patch(
          Input.pair(slug.at("api", "goals"), Input.body(Operation.json[Goal.Patch])),
          Output.body(Operation.json[Goal])
        )
      )
    case DeleteGoal =>
      Operation(
        id = Operation.Id("goal_delete"),
        summary = Operation.Summary("delete a research goal; its links and old slugs go with it, its sub-goals stay"),
        surfaces = writable(Rationale("deleting a goal is a person's decision; master exposes no MCP tool for it")),
        exchange = Exchange.delete(slug.at("api", "goals"), Output.body(Operation.json[Goal.Deleted]))
      )
    case RenameGoal =>
      Operation(
        id = Operation.Id("goal_rename"),
        summary = Operation.Summary(
          "give a goal a new slug — sub-goals, links and schedules follow; the old slug stays an alias: every " +
            "read and write that names it goes to the goal under its new slug"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.pair(slug.at("api", "goals").followedBy("rename"), Input.body(Operation.json[Goal.Rename])),
          Output.body(Operation.json[Goal.Renamed])
        )
      )
    case LinkGoal =>
      Operation(
        id = Operation.Id("goal_links"),
        summary = Operation.Summary(
          "link a research goal to what it is about: a source (citekey), an article (slug), a literature search " +
            "query (what the goal's acquisition sweep searches for) or a queue item (id); a link already there " +
            "keeps its note unless a new one is given"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.pair(slug.at("api", "goals").followedBy("links"), Input.body(Operation.json[Goal.LinkAdd])),
          Output.body(Operation.json[Goal.Link])
        )
      )
    case UnlinkGoal =>
      Operation(
        id = Operation.Id("goal_unlink"),
        summary = Operation.Summary("remove one link of a research goal"),
        surfaces = Surfaces.All,
        exchange = Exchange.delete(
          Input
            .triple(
              slug,
              Input.query(query[Kind]("kind").description("source, article, query or queue-item")),
              Input.query(query[Goal.Link.Ref]("ref").description("the citekey, slug, query or item id"))
            )
            .at("api", "goals")
            .followedBy("links"),
          Output.body(Operation.json[Goal.Link.Removed])
        )
      )
