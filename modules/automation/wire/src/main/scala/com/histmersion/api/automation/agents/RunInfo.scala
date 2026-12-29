package com.histmersion
package api.automation.agents

import api.automation.models.ProbeInfo
import api.kernel.Markdown
import api.kernel.creator.Creation
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

import java.time.Instant
import java.util.{Locale, UUID}

final case class RunInfo(
    id: RunInfo.Id,
    pipeline: RunInfo.Pipeline,
    target: RunInfo.Target,
    status: RunInfo.Status,
    params: RunInfo.Document,
    dryRun: RunInfo.Dry,
    context: RunInfo.Context,
    observed: RunInfo.Observed,
    usage: ProbeInfo.Usage,
    costUsd: ProbeInfo.Usd,
    creator: Creation,
    createdAt: RunInfo.At,
    updatedAt: RunInfo.At
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object RunInfo:
  type PromptHash = PromptHash.T
  object PromptHash extends Newtype[String, Pure]

  type Id = Id.T
  object Id extends Newtype[UUID, Pure]
  type Pipeline = Pipeline.T
  object Pipeline extends Newtype[String, Pure]
  type Target = Target.T
  object Target extends Newtype[String, Pure]
  type Status = Status.T
  object Status extends Newtype[String, Pure]:
    def alternatives(asked: Status): Vector[Status] =
      unwrap(asked).split(',').toVector.map(_.trim).filter(_.nonEmpty).distinct.map(carry)
  type Document = Document.T
  object Document extends Newtype[String, Pure]
  type Dry = Dry.T
  object Dry extends Newtype[Boolean, Pure]
  type At = At.T
  object At extends Newtype[Instant, Pure]
  type Version = Version.T
  object Version extends Newtype[Int, Pure]
  type TargetKind = TargetKind.T
  object TargetKind extends Newtype[String, Pure]
  type Citekey = Citekey.T
  object Citekey extends Newtype[String, Pure]
  type Model = Model.T
  object Model extends Newtype[String, Pure]
  type BudgetUsd = BudgetUsd.T
  object BudgetUsd extends Newtype[BigDecimal, Pure]:
    def admitted(value: BudgetUsd): Option[BudgetUsd] = Option.when(unwrap(value) >= 0)(value)
  type BudgetTokens = BudgetTokens.T
  object BudgetTokens extends Newtype[Long, Pure]:
    def admitted(value: BudgetTokens): Option[BudgetTokens] = Option.when(unwrap(value) >= 0)(value)
  type AcquireItem = AcquireItem.T
  object AcquireItem extends Newtype[Int, Pure]
  type Goal = Goal.T
  object Goal extends Newtype[String, Pure]
  type Origin = Origin.T
  object Origin extends Newtype[String, Pure]
  type Manager = Manager.T
  object Manager extends Newtype[String, Pure]
  type ManagerItem = ManagerItem.T
  object ManagerItem extends Newtype[Long, Pure]
  type Progress = Progress.T
  object Progress extends Newtype[String, Pure]
  type Warning = Warning.T
  object Warning extends Newtype[String, Pure]
  type Seq = Seq.T
  object Seq extends Newtype[Int, Pure]
  type Name = Name.T
  object Name extends Newtype[String, Pure]
  type Attempt = Attempt.T
  object Attempt extends Newtype[Int, Pure]
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]
  type Error = Error.T
  object Error extends Newtype[String, Pure]
  type Turns = Turns.T
  object Turns extends Newtype[Int, Pure]
  type Number = Number.T
  object Number extends Newtype[Int, Pure]
  type Role = Role.T
  object Role extends Newtype[String, Pure]
  type Text = Text.T
  object Text extends Newtype[String, Pure]
  type Tool = Tool.T
  object Tool extends Newtype[String, Pure]
  type Latency = Latency.T
  object Latency extends Newtype[Int, Pure]

  type Provider = Provider.T
  object Provider extends Newtype[String, Pure]
  type TimeBound = TimeBound.T
  object TimeBound extends Newtype[String, Pure]
  type Subject = Subject.T
  object Subject extends Newtype[String, Pure]
  type Count = Count.T
  object Count extends Newtype[Int, Pure]
  type Value = Value.T
  object Value extends Newtype[String, Pure]

  enum Dimension derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("pipeline") case Pipeline
    @named("origin") case Origin
    @named("manager") case Manager
    @named("model") case Model
    @named("provider") case Provider

  @encodedName("RunStateCount")
  final case class StateCount(status: Status, count: Count) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("RunFacetValue")
  final case class ValueCount(value: Value, count: Count) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("RunFacet")
  final case class Facet(dimension: Dimension, values: Vector[ValueCount])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("RunPaging")
  final case class Paging(total: Count, next: Option[Id], states: Vector[StateCount], facets: Vector[Facet])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("RunListing")
  final case class Listed(runs: Vector[RunInfo], page: Paging) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("RunCounts")
  final case class Counts(total: Count, states: Vector[StateCount]) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("RunContext")
  final case class Context(
      version: Option[Version],
      targetKind: Option[TargetKind],
      citekey: Option[Citekey],
      model: Option[Model],
      budgetUsd: Option[BudgetUsd],
      budgetTokens: Option[BudgetTokens],
      acquireItem: Option[AcquireItem],
      goal: Option[Goal],
      parent: Option[Id],
      origin: Option[Origin],
      manager: Option[Manager],
      managerItem: Option[ManagerItem]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("RunObserved")
  final case class Observed(
      progress: Option[Progress],
      error: Option[Document],
      warnings: Vector[Warning],
      result: Option[Document],
      resumeAt: Option[At],
      heartbeat: Option[At]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("RunMessage")
  final case class Message(
      n: Number,
      role: Role,
      content: Option[Text],
      tool: Option[Tool],
      input: Option[Text],
      result: Option[Text],
      latency: Option[Latency]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("RunStep")
  final case class Step(
      seq: Seq,
      name: Name,
      status: Status,
      output: Document,
      attempt: Attempt,
      kind: Kind,
      model: Option[Model],
      actualModel: Option[Model],
      usage: ProbeInfo.Usage,
      costUsd: ProbeInfo.Usd,
      error: Option[Error],
      started: At,
      finished: At,
      wouldWrite: Option[Document],
      firstCallTokens: Option[ProbeInfo.Tokens],
      turns: Option[Turns],
      trace: Vector[Message],
      promptHash: Option[PromptHash],
      errorEntries: Option[Document]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("RunDetail")
  final case class Detail(run: RunInfo, steps: Vector[Step]) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("RunCompared")
  final case class Compared(rows: Vector[Compared.Row], sections: Vector[Compared.Section])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Compared:
    type Label = Label.T
    object Label extends Newtype[String, Pure]
    type Cell = Cell.T
    object Cell extends Newtype[String, Pure]

    @encodedName("RunComparedRow")
    final case class Row(label: Label, cells: Vector[Cell]) derives KindlingsJsonValueCodec, KindlingsSchema

    @encodedName("RunComparedSection")
    final case class Section(title: Label, lines: Vector[Cell]) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("RunStatusReply")
  final case class StatusReply(runs: Vector[Detail], page: Option[Paging], outputs: Option[Compared])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Asked:
    import kernel.boundary.json.WireConfig.Strict.given

    @encodedName("RunListQuery")
    final case class ListQuery(
        status: Option[Vector[Status]],
        pipeline: Option[Vector[Pipeline]],
        manager: Option[Vector[Manager]],
        goal: Option[Goal],
        model: Option[Vector[Model]],
        provider: Option[Vector[Provider]],
        origin: Option[Vector[Origin]],
        since: Option[TimeBound],
        until: Option[TimeBound],
        subject: Option[Subject],
        limit: Option[Count],
        before: Option[Id],
        upTo: Option[Id]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

    object ListQuery:
      def empty: ListQuery = ListQuery(
        status = None,
        pipeline = None,
        manager = None,
        goal = None,
        model = None,
        provider = None,
        origin = None,
        since = None,
        until = None,
        subject = None,
        limit = None,
        before = None,
        upTo = None
      )

    @encodedName("RunStart")
    final case class Start(
        pipeline: Pipeline,
        target: Target,
        params: Option[Document],
        dryRun: Option[Dry],
        model: Option[Model],
        budgetUsd: Option[BudgetUsd],
        budgetTokens: Option[BudgetTokens],
        acquireItem: Option[AcquireItem],
        goal: Option[Goal],
        parent: Option[Id],
        createdBy: Option[Creation.By],
        via: Option[Creation.Via],
        fix: Option[RunOptions.Switch],
        rounds: Option[Count],
        title: Option[Text],
        kind: Option[Text],
        query: Option[Text],
        topics: Option[Vector[Text]],
        tags: Option[Vector[Text]],
        modelFor: Option[Vector[RunOptions.Model]]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

    @encodedName("RunResume")
    final case class Resume(budgetUsd: Option[BudgetUsd], budgetTokens: Option[BudgetTokens])
        derives KindlingsJsonValueCodec,
          KindlingsSchema

    @encodedName("RunStatusQuery")
    final case class StatusQuery(
        id: Option[Id],
        compare: Option[Vector[Id]],
        status: Option[Status],
        pipeline: Option[Pipeline],
        goal: Option[Goal],
        filter: Option[ListQuery]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

  export Asked.{ListQuery, Resume, Start, StatusQuery}

  def markdown(run: RunInfo): Markdown = Markdown.lines(
    Vector(
      s"## ${run.id.shown}",
      s"`${run.pipeline.shown}` · `${run.target.shown}` · **${run.status.shown}**",
      s"${run.usage.input.shown} in / ${run.usage.output.shown} out · ${ProbeInfo.Usd.markdown(run.costUsd).shown}"
    ) ++ run.observed.progress.map(_.shown) ++ run.observed.warnings.map(value => s"- ${value.shown}") ++
      run.observed.error.map(value => s"```json\n${value.shown}\n```")
  )

  def listed(runs: Vector[RunInfo]): Markdown =
    if runs.isEmpty then Markdown.lines(Vector("_No runs._"))
    else
      Markdown.lines(
        runs.map(run => s"- `${run.id.shown}` ${run.pipeline.shown} ${run.target.shown}: ${run.status.shown}")
      )

  def listed(answer: Listed): Markdown = Markdown.lines(
    Vector(s"### ${answer.runs.size.toString} of ${answer.page.total.shown} run(s)", listed(answer.runs).shown) ++
      answer.page.states.map(value => s"- ${value.status.shown}: ${value.count.shown}") ++
      answer.page.facets.flatMap(facet =>
        Vector(s"### By ${facet.dimension.toString.toLowerCase(Locale.ROOT)}") ++
          facet.values.map(value => s"- ${value.value.shown}: ${value.count.shown}")
      ) ++
      answer.page.next.map(value => s"_More: before=${value.shown}_")
  )

  def detail(detail: Detail): Markdown = Markdown.lines(
    Vector(markdown(detail.run).shown) ++ detail.steps.flatMap(step =>
      Vector(
        s"### ${step.seq.shown}. ${step.name.shown} (${step.status.shown}, attempt ${step.attempt.shown})",
        s"${step.model.fold("code")(_.shown)} → ${step.actualModel.fold("unreported")(_.shown)} · ${ProbeInfo.Usd.markdown(step.costUsd).shown}",
        s"```json\n${step.output.shown}\n```"
      ) ++ step.promptHash.map(hash => s"System prompt: `${hash.shown}`") ++ step.error.map(
        _.shown
      ) ++ step.errorEntries.map(document => s"```json\n${document.shown}\n```") ++ step.trace.map(message =>
        s"- ${message.n.shown} ${message.role.shown}: ${message.content.fold("")(_.shown)}" +
          message.tool.fold("")(tool => s" `${tool.shown}`") + message.result.fold("")(result => s" ${result.shown}")
      )
    )
  )

  def counted(answer: Counts): Markdown = Markdown.lines(
    Vector(s"### ${answer.total.shown} run(s)") ++ answer.states.map(value =>
      s"- ${value.status.shown}: ${value.count.shown}"
    )
  )

  def status(reply: StatusReply): Markdown =
    reply.page match
      case Some(page) => listed(Listed(reply.runs.map(_.run), page))
      case None       =>
        if reply.runs.isEmpty then listed(Vector.empty)
        else
          Markdown.lines(
            reply.runs.map(value => detail(value).shown) ++
              reply.outputs.map(outputs => compared(reply.runs.map(_.run.id), outputs).shown)
          )

  def compared(runs: Vector[Id], outputs: Compared): Markdown =
    val table =
      if outputs.rows.isEmpty then Vector.empty
      else
        Vector(
          s"| | ${runs.map(_.shown.take(8)).mkString(" | ")} |",
          s"|---|${runs.map(_ => "---").mkString("|")}|"
        ) ++ outputs.rows.map(row => s"| ${row.label.shown} | ${row.cells.map(_.shown).mkString(" | ")} |")
    val sections = outputs.sections.flatMap(section =>
      Vector(s"### ${section.title.shown}") ++
        (if section.lines.isEmpty then Vector("_None._") else section.lines.map(line => s"- ${line.shown}"))
    )
    Markdown.lines(Vector("## Outputs") ++ table ++ sections)
