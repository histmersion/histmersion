package com.histmersion
package api.automation.managers

import api.automation.goals.Goal as WireGoal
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
import sttp.tapir.{path, query}

sealed trait ManagerOperations[I, O]

object ManagerOperations extends Catalogue[ManagerOperations], Rendered[ManagerOperations]:
  case object ListManagers extends ManagerOperations[Unit, ManagerInfo.List] with Requires[Permission.ResearchRead]
  case object ShowManager
      extends ManagerOperations[ManagerInfo.Id, ManagerInfo.Detail]
      with Requires[Permission.ResearchRead]
  case object CreateManager
      extends ManagerOperations[ManagerInfo.Create, ManagerInfo]
      with Requires[Permission.ResearchWrite]
  case object UpdateManager
      extends ManagerOperations[(ManagerInfo.Id, ManagerInfo.Update), ManagerInfo]
      with Requires[Permission.ResearchWrite]
  case object DeleteManager
      extends ManagerOperations[ManagerInfo.Id, ManagerInfo.Deleted]
      with Requires[Permission.ResearchWrite]
  case object PauseManager
      extends ManagerOperations[(ManagerInfo.Id, Option[ManagerInfo.Flag]), ManagerInfo]
      with Requires[Permission.ResearchWrite]
  case object ResumeManager
      extends ManagerOperations[ManagerInfo.Id, ManagerInfo]
      with Requires[Permission.ResearchWrite]
  case object StopManager extends ManagerOperations[ManagerInfo.Id, ManagerInfo] with Requires[Permission.ResearchWrite]
  case object ListItems
      extends ManagerOperations[
        (ManagerInfo.Id, Option[ManagerInfo.Status], Option[ManagerInfo.Count], Option[ManagerInfo.Count]),
        ManagerInfo.ItemPage
      ]
      with Requires[Permission.ResearchRead]
  case object AddItems
      extends ManagerOperations[(ManagerInfo.Id, ManagerInfo.Add), ManagerInfo.Added]
      with Requires[Permission.ResearchWrite]
  case object PatchItem
      extends ManagerOperations[(ManagerInfo.Id, ManagerInfo.ItemId, ManagerInfo.Patch), ManagerInfo.Item]
      with Requires[Permission.ResearchWrite]
  case object ListHints
      extends ManagerOperations[(ManagerInfo.Id, Option[ManagerInfo.Flag]), ManagerInfo.Hints]
      with Requires[Permission.ResearchRead]
  case object AddHint
      extends ManagerOperations[(ManagerInfo.Id, ManagerInfo.HintAdd), ManagerInfo.HintAdded]
      with Requires[Permission.ResearchWrite]
  case object RetireHint
      extends ManagerOperations[(ManagerInfo.Id, ManagerInfo.HintId), ManagerInfo.HintRetired]
      with Requires[Permission.ResearchWrite]
  case object ListEvents
      extends ManagerOperations[
        (ManagerInfo.Id, Option[ManagerInfo.EventId], Option[ManagerInfo.Count]),
        ManagerInfo.EventPage
      ]
      with Requires[Permission.ResearchRead]
  case object Enqueue
      extends ManagerOperations[ManagerInfo.Enqueue, ManagerInfo.Added]
      with Requires[Permission.ResearchWrite]
  case object ListSchedules
      extends ManagerOperations[Option[WireGoal.Slug], ManagerInfo.Schedules]
      with Requires[Permission.ResearchRead]
  case object SetSchedule
      extends ManagerOperations[(WireGoal.Slug, ManagerInfo.Sweep, ManagerInfo.ScheduleSet), ManagerInfo.Schedule]
      with Requires[Permission.ResearchWrite]
  case object RemoveSchedule
      extends ManagerOperations[(WireGoal.Slug, ManagerInfo.Sweep), ManagerInfo.ScheduleRemoved]
      with Requires[Permission.ResearchWrite]
  case object CreateArea
      extends ManagerOperations[ManagerInfo.Area, ManagerInfo.AreaCreated]
      with Requires[Permission.ResearchWrite]

  def operations: Vector[Catalogue.Declared[ManagerOperations, ?, ?]] =
    val listed: Catalogue.Declared[ManagerOperations, ?, ?] = declare(ListManagers)
    val created: Catalogue.Declared[ManagerOperations, ?, ?] = declare(CreateManager)
    val enqueued: Catalogue.Declared[ManagerOperations, ?, ?] = declare(Enqueue)
    val schedules: Catalogue.Declared[ManagerOperations, ?, ?] = declare(ListSchedules)
    val area: Catalogue.Declared[ManagerOperations, ?, ?] = declare(CreateArea)
    val scheduled: Catalogue.Declared[ManagerOperations, ?, ?] = declare(SetSchedule)
    val unscheduled: Catalogue.Declared[ManagerOperations, ?, ?] = declare(RemoveSchedule)
    val items: Catalogue.Declared[ManagerOperations, ?, ?] = declare(ListItems)
    val added: Catalogue.Declared[ManagerOperations, ?, ?] = declare(AddItems)
    val patched: Catalogue.Declared[ManagerOperations, ?, ?] = declare(PatchItem)
    val hints: Catalogue.Declared[ManagerOperations, ?, ?] = declare(ListHints)
    val hinted: Catalogue.Declared[ManagerOperations, ?, ?] = declare(AddHint)
    val retired: Catalogue.Declared[ManagerOperations, ?, ?] = declare(RetireHint)
    val events: Catalogue.Declared[ManagerOperations, ?, ?] = declare(ListEvents)
    val paused: Catalogue.Declared[ManagerOperations, ?, ?] = declare(PauseManager)
    val resumed: Catalogue.Declared[ManagerOperations, ?, ?] = declare(ResumeManager)
    val stopped: Catalogue.Declared[ManagerOperations, ?, ?] = declare(StopManager)
    val shown: Catalogue.Declared[ManagerOperations, ?, ?] = declare(ShowManager)
    val updated: Catalogue.Declared[ManagerOperations, ?, ?] = declare(UpdateManager)
    val deleted: Catalogue.Declared[ManagerOperations, ?, ?] = declare(DeleteManager)
    Vector(
      listed,
      created,
      enqueued,
      schedules,
      area,
      scheduled,
      unscheduled,
      items,
      added,
      patched,
      hints,
      hinted,
      retired,
      events,
      paused,
      resumed,
      stopped,
      shown,
      updated,
      deleted
    )

  override def words[I, O](declared: ManagerOperations[I, O]): Vector[Command.Word] = declared match
    case ListManagers   => Vector(Command.Word("agent"), Command.Word("managers"))
    case ShowManager    => manager(Command.Word("status"))
    case CreateManager  => manager(Command.Word("new"))
    case UpdateManager  => manager(Command.Word("config"))
    case DeleteManager  => manager(Command.Word("delete"))
    case PauseManager   => manager(Command.Word("pause"))
    case ResumeManager  => manager(Command.Word("resume"))
    case StopManager    => manager(Command.Word("stop"))
    case ListItems      => manager(Command.Word("items"))
    case AddItems       => manager(Command.Word("enqueue"))
    case PatchItem      => manager(Command.Word("item"))
    case ListHints      => manager(Command.Word("hints"))
    case AddHint        => manager(Command.Word("hint"))
    case RetireHint     => manager(Command.Word("unhint"))
    case ListEvents     => manager(Command.Word("events"))
    case Enqueue        => Vector(Command.Word("agent"), Command.Word("enqueue"))
    case ListSchedules  => Vector(Command.Word("goals"), Command.Word("schedules"))
    case SetSchedule    => Vector(Command.Word("goals"), Command.Word("schedule"))
    case RemoveSchedule => Vector(Command.Word("goals"), Command.Word("unschedule"))
    case CreateArea     => Vector(Command.Word("goals"), Command.Word("area"))

  private def manager(word: Command.Word): Vector[Command.Word] =
    Vector(Command.Word("agent"), Command.Word("manager"), word)

  private type ProjectionText = ProjectionText.T
  private object ProjectionText extends Newtype[String, Pure]:
    private[ManagerOperations] def of(text: String): ProjectionText = carry(text)

  private def name(text: String): Command.Parameter.Name = Command.Parameter.Name.lift.carried(ProjectionText.of(text))

  private def field(same: String, encoding: Projection.Encoding): Projection.Field =
    Projection.Field(name(same), Vector(name(same)), encoding)

  private def renamed(option: Command.Parameter.Name, path: Vector[Command.Parameter.Name])(
      encoding: Projection.Encoding
  ): Projection.Field = Projection.Field(option, path, encoding)

  private def fields(found: Projection.Field*): Option[Projection] =
    Some(Projection(fields = found.toVector, confirmation = None, job = None))

  private def settings: Projection.Field =
    renamed(option = name("set"), path = Vector(name("settings")))(Projection.Encoding.Repeated)

  private def targets: Projection.Field =
    renamed(option = name("target"), path = Vector(name("targets")))(Projection.Encoding.Repeated)

  override def projection[I, O](declared: ManagerOperations[I, O]): Option[Projection] = declared match
    case CreateManager =>
      fields(
        field("kind", Projection.Encoding.Text),
        field("goal", Projection.Encoding.Text),
        settings,
        field("active", Projection.Encoding.Json),
        field("cron", Projection.Encoding.Text)
      )
    case UpdateManager => fields(settings, field("cron", Projection.Encoding.Text))
    case AddItems      =>
      fields(field("kind", Projection.Encoding.Text), targets, field("priority", Projection.Encoding.Json))
    case Enqueue =>
      fields(
        field("kind", Projection.Encoding.Text),
        targets,
        field("goal", Projection.Encoding.Text),
        field("priority", Projection.Encoding.Json)
      )
    case PatchItem =>
      fields(
        field("action", Projection.Encoding.Text),
        field("priority", Projection.Encoding.Json),
        field("until", Projection.Encoding.Text),
        renamed(option = name("until-source"), path = Vector(name("untilSource")))(Projection.Encoding.Text),
        field("reason", Projection.Encoding.Text)
      )
    case AddHint =>
      fields(
        field("text", Projection.Encoding.Text),
        field("item", Projection.Encoding.Json),
        field("once", Projection.Encoding.Json),
        field("author", Projection.Encoding.Text),
        field("propose", Projection.Encoding.Json),
        field("suggest", Projection.Encoding.Json)
      )
    case SetSchedule =>
      fields(
        field("cron", Projection.Encoding.Text),
        field("enabled", Projection.Encoding.Json),
        renamed(option = name("budget-usd"), path = Vector(name("budgetUsd")))(Projection.Encoding.Json)
      )
    case CreateArea =>
      fields(
        field("slug", Projection.Encoding.Text),
        renamed(option = name("title"), path = Vector(name("goal"), name("title")))(Projection.Encoding.Text),
        field("plan", Projection.Encoding.Json),
        field("seed", Projection.Encoding.Json),
        field("watch", Projection.Encoding.Repeated)
      )
    case ListManagers | ShowManager | DeleteManager | PauseManager | ResumeManager | StopManager | ListItems |
        ListHints | RetireHint | ListEvents | ListSchedules | RemoveSchedule =>
      None

  def markdown[I, O](declared: ManagerOperations[I, O], asked: I, answer: O): Markdown = declared match
    case ListManagers   => ManagerInfo.List.markdown(answer)
    case ShowManager    => ManagerInfo.Detail.markdown(answer)
    case CreateManager  => answer.markdown
    case UpdateManager  => answer.markdown
    case PauseManager   => answer.markdown
    case ResumeManager  => answer.markdown
    case StopManager    => answer.markdown
    case DeleteManager  => ManagerInfo.Deleted.markdown(answer)
    case ListItems      => ManagerInfo.ItemPage.markdown(answer)
    case AddItems       => ManagerInfo.Added.markdown(answer)
    case Enqueue        => ManagerInfo.Added.markdown(answer)
    case PatchItem      => ManagerInfo.Item.markdown(answer)
    case ListHints      => ManagerInfo.Hints.markdown(answer)
    case AddHint        => ManagerInfo.HintAdded.markdown(answer)
    case RetireHint     => ManagerInfo.HintRetired.markdown(answer)
    case ListEvents     => ManagerInfo.EventPage.markdown(answer)
    case ListSchedules  => ManagerInfo.Schedules.markdown(answer)
    case SetSchedule    => ManagerInfo.Schedule.markdown(answer)
    case RemoveSchedule => ManagerInfo.ScheduleRemoved.markdown(answer)
    case CreateArea     => ManagerInfo.AreaCreated.markdown(answer)

  private def id: Input[ManagerInfo.Id] =
    Input.capture(path[ManagerInfo.Id]("id").description("the manager: review, enrich, seed:<goal> or watch:<goal>"))

  private def managed: Input[ManagerInfo.Id] = id.at("api", "agents", "managers")

  private def goal: Input[WireGoal.Slug] =
    Input.capture(path[WireGoal.Slug]("slug").description("the goal's slug"))

  private def sweep: Input[ManagerInfo.Sweep] =
    Input.capture(path[ManagerInfo.Sweep]("sweep").description("acquisition or currency"))

  def operation[I, O](declared: ManagerOperations[I, O]): Operation[I, O] = declared match
    case ListManagers =>
      Operation(
        id = Operation.Id("managers"),
        summary = Operation.Summary(
          "the process managers: each one's state, settings, items by status and by kind, runs in flight and last event"
        ),
        surfaces = Surfaces.All,
        exchange =
          Exchange.get(Input.empty.at("api", "agents", "managers"), Output.body(Operation.json[ManagerInfo.List]))
      )
    case ShowManager =>
      Operation(
        id = Operation.Id("manager"),
        summary = Operation.Summary("one process manager: its items in flight, its live hints and its newest events"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(managed, Output.body(Operation.json[ManagerInfo.Detail]))
      )
    case CreateManager =>
      Operation(
        id = Operation.Id("manager_create"),
        summary = Operation.Summary(
          "create a process manager of a registered kind: library-wide (its id is the kind) or for a goal " +
            "(<kind>:<goal>); settings as key=value over the kind's defaults, a cron in UTC checked against the " +
            "least interval; created paused unless active is true"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.body(Operation.json[ManagerInfo.Create]).at("api", "agents", "managers"),
          Output.body(Operation.json[ManagerInfo])
        )
      )
    case UpdateManager =>
      Operation(
        id = Operation.Id("manager_update"),
        summary = Operation.Summary(
          "replace a manager's settings (key=value, over its kind's defaults) and/or its cron; an empty cron clears it"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.put(
          Input.pair(managed, Input.body(Operation.json[ManagerInfo.Update])),
          Output.body(Operation.json[ManagerInfo])
        )
      )
    case DeleteManager =>
      Operation(
        id = Operation.Id("manager_delete"),
        summary =
          Operation.Summary("delete a manager with its items, hints and events; its runs in flight are cancelled"),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("deleting a manager is a person's decision; master exposed no MCP tool for it")
        ),
        exchange = Exchange.delete(managed, Output.body(Operation.json[ManagerInfo.Deleted]))
      )
    case PauseManager =>
      Operation(
        id = Operation.Id("manager_pause"),
        summary = Operation.Summary(
          "pause a manager: it starts no new runs; its runs in flight go on unless runs is true, which pauses them too"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input
            .pair(
              managed.followedBy("pause"),
              Input.query(query[Option[ManagerInfo.Flag]]("runs").description("pause its runs in flight as well"))
            ),
          Output.body(Operation.json[ManagerInfo])
        )
      )
    case ResumeManager =>
      Operation(
        id = Operation.Id("manager_resume"),
        summary = Operation.Summary("resume a manager, and the runs a pause with runs paused"),
        surfaces = Surfaces.All,
        exchange = Exchange.post(managed.followedBy("resume"), Output.body(Operation.json[ManagerInfo]))
      )
    case StopManager =>
      Operation(
        id = Operation.Id("manager_stop"),
        summary = Operation.Summary("stop a manager: its runs in flight and its open items are cancelled"),
        surfaces = Surfaces.All,
        exchange = Exchange.post(managed.followedBy("stop"), Output.body(Operation.json[ManagerInfo]))
      )
    case ListItems =>
      Operation(
        id = Operation.Id("manager_items"),
        summary = Operation.Summary(
          "a manager's items, the most urgent first (priority, then not-before, then id), of one status when given " +
            "(pending|held|active|done|stopped|failed|cancelled), a page at a time"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.quadruple(
            managed.followedBy("items"),
            Input.query(query[Option[ManagerInfo.Status]]("status").description("only items of this status")),
            Input.query(query[Option[ManagerInfo.Count]]("offset").description("how many items to skip")),
            Input.query(query[Option[ManagerInfo.Count]]("limit").description("how many items to return"))
          ),
          Output.body(Operation.json[ManagerInfo.ItemPage])
        )
      )
    case AddItems =>
      Operation(
        id = Operation.Id("manager_enqueue"),
        summary = Operation.Summary(
          "drive targets through one manager as items of one of its kind's item kinds; a settled item is reopened, " +
            "an open one keeps the greater priority; the kind says which targets it skipped and why"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.pair(managed.followedBy("items"), Input.body(Operation.json[ManagerInfo.Add])),
          Output.body(Operation.json[ManagerInfo.Added])
        )
      )
    case PatchItem =>
      Operation(
        id = Operation.Id("manager_item"),
        summary = Operation.Summary(
          "change one item: hold (until a date, until a source with this DOI or citekey exists, or until released), " +
            "release, skip (its run is cancelled), reopen (its counters reset) or priority"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.patch(
          Input.triple(
            managed.followedBy("items"),
            Input.capture(path[ManagerInfo.ItemId]("item").description("the item's number")),
            Input.body(Operation.json[ManagerInfo.Patch])
          ),
          Output.body(Operation.json[ManagerInfo.Item])
        )
      )
    case ListHints =>
      Operation(
        id = Operation.Id("manager_hints"),
        summary = Operation.Summary("a manager's live hints, or every hint it was given when all is true"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.pair(
            managed.followedBy("hints"),
            Input.query(query[Option[ManagerInfo.Flag]]("all").description("include retired and used hints"))
          ),
          Output.body(Operation.json[ManagerInfo.Hints])
        )
      )
    case AddHint =>
      Operation(
        id = Operation.Id("manager_hint"),
        summary = Operation.Summary(
          "give a manager a hint its runs read (standing unless once; about one item when given). A person's hint " +
            "may carry an action (prioritise, hold, skip) applied at once; with propose the effect waits for a " +
            "person's approval, with suggest the hint-effect workflow proposes the action for approval"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.pair(managed.followedBy("hints"), Input.body(Operation.json[ManagerInfo.HintAdd])),
          Output.body(Operation.json[ManagerInfo.HintAdded])
        )
      )
    case RetireHint =>
      Operation(
        id = Operation.Id("manager_unhint"),
        summary = Operation.Summary("retire one of a manager's hints: no later run reads it"),
        surfaces = Surfaces.All,
        exchange = Exchange.delete(
          Input.pair(
            managed.followedBy("hints"),
            Input.capture(path[ManagerInfo.HintId]("hint").description("the hint's number"))
          ),
          Output.body(Operation.json[ManagerInfo.HintRetired])
        )
      )
    case ListEvents =>
      Operation(
        id = Operation.Id("manager_events"),
        summary = Operation.Summary("a manager's events, newest first, a page before an event at a time"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.triple(
            managed.followedBy("events"),
            Input.query(query[Option[ManagerInfo.EventId]]("before").description("only events older than this one")),
            Input.query(query[Option[ManagerInfo.Count]]("limit").description("how many events to return"))
          ),
          Output.body(Operation.json[ManagerInfo.EventPage])
        )
      )
    case Enqueue =>
      Operation(
        id = Operation.Id("enqueue"),
        summary = Operation.Summary(
          "drive targets through the manager whose kind declares the item kind: a library-wide manager, or the " +
            "goal's (the goal given, else the first target); a settled item is reopened"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.body(Operation.json[ManagerInfo.Enqueue]).at("api", "agents", "enqueue"),
          Output.body(Operation.json[ManagerInfo.Added])
        )
      )
    case ListSchedules =>
      Operation(
        id = Operation.Id("goal_schedules"),
        summary = Operation.Summary(
          "the goals' schedules, every goal's or one goal's: the acquisition and currency sweeps of its watcher " +
            "watch:<goal>, with their cron, next firing and last run, and any schedule not yet converted"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .query(query[Option[WireGoal.Slug]]("goal").description("only this goal's schedules"))
            .at("api", "agents", "schedules"),
          Output.body(Operation.json[ManagerInfo.Schedules])
        )
      )
    case SetSchedule =>
      Operation(
        id = Operation.Id("goal_schedule"),
        summary = Operation.Summary(
          "set a goal's acquisition or currency schedule: a sweep of its watcher watch:<goal>, created paused, its " +
            "one cron (UTC, checked against the least interval) shared by both sweeps; enabled false takes the " +
            "sweep out"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.put(
          Input.triple(
            goal.at("api", "goals").followedBy("schedules"),
            sweep,
            Input.body(Operation.json[ManagerInfo.ScheduleSet])
          ),
          Output.body(Operation.json[ManagerInfo.Schedule])
        )
      )
    case RemoveSchedule =>
      Operation(
        id = Operation.Id("goal_unschedule"),
        summary = Operation.Summary("remove a goal's acquisition or currency schedule; its open item is cancelled"),
        surfaces = Surfaces.All,
        exchange = Exchange.delete(
          Input.pair(goal.at("api", "goals").followedBy("schedules"), sweep),
          Output.body(Operation.json[ManagerInfo.ScheduleRemoved])
        )
      )
    case CreateArea =>
      Operation(
        id = Operation.Id("goal_area"),
        summary = Operation.Summary(
          "a new research area in one operation: the goal (created, never replaced), and as asked its plan-goal " +
            "run, its seeding manager seed:<goal> with the item proposing its articles, and its watcher " +
            "watch:<goal> with these settings and an item per sweep; all of it or none of it"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.body(Operation.json[ManagerInfo.Area]).at("api", "goals", "areas"),
          Output.body(Operation.json[ManagerInfo.AreaCreated])
        )
      )
