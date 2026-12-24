package com.histmersion
package domain.automation.models

import api.automation.models.{DoctorInfo, ModelsInfo, ProbeInfo}
import domain.automation.agents.{AgentRole, ProbeTools}
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration, Instant}

import scala.annotation.tailrec
import scala.caps.SharedCapability

final class ProviderControllers(
    settings: ModelSettingsService,
    defaults: Live[ModelSettings.Defaults],
    picker: ModelPicker,
    clients: ModelClients,
    spending: ReservingClients.Settings,
    subjects: ProviderControllers.Subjects,
    tools: ProbeTools.Lender^,
    answer: Answer[ProbeInfo.Answer],
    limits: Live[ModelStep.Limits],
    clock: Clock
) extends SharedCapability:
  import ProviderControllers.*

  def doctor(offline: Option[DoctorInfo.Offline]): Either[Problems, DoctorInfo] =
    val reach = DoctorInfo.Offline.reach(offline)
    for
      saved <- settings.saved
      chains = AgentRole.values.toVector.map(role => role -> saved.chain(role, defaults.current).value)
      chained = chains.flatMap((_, chain) => chain.toOption.toVector.flatMap(_.models)).distinct
      providers <- clients.providers
    yield DoctorInfo(
      reach,
      providers.map(provider => examined(provider, chained.filter(_.provider == provider.name), reach)),
      global(chains) ++ chained
        .map(_.provider)
        .distinct
        .filterNot(name => providers.exists(_.name == name))
        .map(name =>
          check(
            name = s"provider ${name.shown}",
            level = DoctorInfo.Level.Warn,
            detail = "named by a model chain but not installed: its models stay in the chain and are passed over"
          )
        )
    )

  def probe(asked: ProbeInfo.Probe): Either[Problems, ProbeInfo] =
    val started = clock.instant()
    prepared(asked) match
      case Left(problems)                   => Left(problems)
      case Right((subject, chosen, system)) =>
        clients.client(chosen) match
          case Left(problems) => Left(problems)
          case Right(client)  =>
            tools
              .lent(ProviderControllers.failed)((offered, runner) => attempts(client, subject, system, offered, runner))
              .map(probed => shown(subject, chosen, probed, started))

  private def prepared(asked: ProbeInfo.Probe): Either[Problems, (Subject, ModelRef, ToolLoop.System)] =
    for
      subject <- subjects.subject(asked.citekey)
      saved <- settings.saved
      chain <- asked.model match
        case Some(model) =>
          ModelRef.Wire.parsed(ModelRef.Wire.lift.carried(model)).left.map(NonEmptyVector.one).flatMap { ref =>
            Chain.of(Vector(ref))
          }
        case None => saved.chain(AgentRole.Probe, defaults.current).value
      picked <- picker.pick(chain, saved.fallthroughOf(AgentRole.Probe, defaults.current).value)
      chosen <- picked.choice match
        case Chain.Choice.Picked(ref, _)                                   => Right(ref)
        case Chain.Choice.Unusable(passed)                                 => Left(unpicked(passed))
        case Chain.Choice.Exhausted(passed, _, _, _) if passed.nonEmpty    => Left(unpicked(passed))
        case Chain.Choice.Unusable(_) | Chain.Choice.Exhausted(_, _, _, _) =>
          Left(NonEmptyVector.one(Problem.NoModel(AgentRole.Probe)))
      system <- subjects.system
    yield (subject, chosen, system)

  private def shown(subject: Subject, chosen: ModelRef, probed: Probed, started: Instant): ProbeInfo =
    val (result, problems, attempt, calls, used) = probed
    val cost = spending.spending.flatMap(_.billing(chosen)).toOption.map(_.cost(used))
    ProbeInfo(
      model = ModelsInfo.Model.lift.carried(chosen.wire),
      answer = result.answer.toOption,
      rawAnswer = ProbeInfo.Raw.lift.carried(result.raw.excerpt(Attempt.chars(limits.current.answerChars))),
      matchesRecord =
        if problems.isEmpty && result.answer.toOption.exists(found =>
            subjects.matches(subject, found) == ProbeInfo.Matches.Matches
          )
        then ProbeInfo.Matches.Matches
        else ProbeInfo.Matches.Differs,
      toolCalls = calls,
      iterations = ProbeInfo.Count.lift.carried(result.iterations),
      finish = result.finish match
        case ToolLoop.Finish.Answered       => ProbeInfo.Finish.Answered
        case ToolLoop.Finish.IterationLimit => ProbeInfo.Finish.IterationLimit
        case ToolLoop.Finish.TokenLimit     => ProbeInfo.Finish.TokenLimit
        case ToolLoop.Finish.Forced(_)      => ProbeInfo.Finish.Forced
      ,
      usage = ProbeInfo.Usage(
        ProbeInfo.Tokens.lift.carried(used.input),
        ProbeInfo.Tokens.lift.carried(used.output),
        ProbeInfo.Tokens.lift.carried(used.cacheRead),
        ProbeInfo.Tokens.lift.carried(used.cacheWrite)
      ),
      costUsd = cost.map(ProbeInfo.Usd.lift.carried(_)),
      millis = ProbeInfo.Millis.lift.carried(Amount.of(Duration.between(started, clock.instant()).toMillis)),
      problems = problems.map(ModelWording.line),
      attempts = ProbeInfo.Count.lift.carried(Attempt.of(attempt))
    )

  private def attempts(
      client: ModelClient,
      subject: Subject,
      system: ToolLoop.System,
      offered: Vector[ModelTurn.Offered],
      runner: ToolLoop.Runner^
  ): Either[Problems, Probed] =
    val bounds = limits.current.probe
    val most = Attempt.most(bounds.retries)
    val ask = asking(subject)
    @tailrec def next(
        attempt: Int,
        prompt: String,
        calls: Vector[ProbeInfo.ToolCall],
        used: Usage
    ): Either[Problems, Probed] =
      val step = ToolLoop.Step(
        system,
        Message.Text.lift.carried(Words.of(prompt)),
        offered,
        answer,
        bounds.maxIterations,
        bounds.maxTokens
      )
      ToolLoop(step, runner, ToolLoop.Decider.never).run(client, whole(offered)) match
        case Left(problems) => Left(problems)
        case Right(result)  =>
          val spent = used + result.usage
          val called = calls ++ result.ran.map(ran =>
            ProbeInfo.ToolCall.lift.carried(Words.of(s"${ran.call.tool.shown} ${ran.call.input.shown}"))
          )
          val problems = result.answer.fold(undecoded => Vector(undecoded), found => answered(found, subject))
          if problems.nonEmpty && attempt < most then
            next(attempt + 1, ask + retry(problems, result.answer.toOption.map(_ => result.raw)), called, spent)
          else Right((result, problems, attempt, called, spent))
    next(1, ask, Vector.empty, Usage.none)

  private def examined(
      provider: ModelClients.Provider,
      models: Vector[ModelRef],
      reach: DoctorInfo.Reach
  ): DoctorInfo.Provider =
    val used = if models.nonEmpty then DoctorInfo.Used.Used else DoctorInfo.Used.Unused
    val (checks, upstream) = provider.state match
      case ModelClients.State.SwitchedOff =>
        (
          Vector(
            check(
              name = "plugin",
              level = if models.nonEmpty then DoctorInfo.Level.Fail else DoctorInfo.Level.Warn,
              detail = "switched off"
            )
          ),
          Vector.empty
        )
      case ModelClients.State.Registered =>
        val own = clients
          .doctor(
            ModelRef(provider.name, models.headOption.fold(ModelRef.Model(""))(_.model)),
            reach match
              case DoctorInfo.Reach.Offline => ModelClients.Reach.Offline
              case DoctorInfo.Reach.Online  => ModelClients.Reach.Online
          )
          .fold(problems => problems.toVector.map(problem => failing("doctor", problem)), _.checks.map(owned))
        val (listing, ids) = reach match
          case DoctorInfo.Reach.Offline =>
            (
              Vector(check(name = "models listing", level = DoctorInfo.Level.Ok, detail = "offline: not asked")),
              Vector.empty
            )
          case DoctorInfo.Reach.Online => listed(provider.name, models)
        val plugin = DoctorInfo.Check(
          DoctorInfo.Name("plugin"),
          DoctorInfo.Level.Ok,
          DoctorInfo.Detail.lift.carried(provider.title)
        )
        (plugin +: (own ++ listing ++ models.map(buildable)), ids)
    DoctorInfo.Provider(
      provider = DoctorInfo.Name.lift.carried(provider.name),
      title = DoctorInfo.Detail.lift.carried(provider.title),
      state = provider.state match
        case ModelClients.State.Registered  => DoctorInfo.State.Registered
        case ModelClients.State.SwitchedOff => DoctorInfo.State.SwitchedOff
      ,
      used = used,
      models = models.map(ref => ModelsInfo.Model.lift.carried(ref.wire)),
      checks = checks,
      upstream = upstream
    )

  private def listed(
      provider: ModelRef.Provider,
      models: Vector[ModelRef]
  ): (Vector[DoctorInfo.Check], Vector[ModelsInfo.Model]) =
    clients.models(provider) match
      case Left(problems) =>
        (
          problems.toVector.map(problem =>
            failing("models listing", problem, if models.nonEmpty then DoctorInfo.Level.Fail else DoctorInfo.Level.Warn)
          ),
          Vector.empty
        )
      case Right(ids) if ids.isEmpty =>
        (
          Vector(check(name = "models listing", level = DoctorInfo.Level.Ok, detail = "the provider has none")),
          Vector.empty
        )
      case Right(ids) =>
        val upstream = models.map(ref =>
          if ids.contains(ref) then
            check(
              name = s"upstream ${ModelRef.Wire.written(ref.wire)}",
              level = DoctorInfo.Level.Ok,
              detail = "listed by the provider"
            )
          else
            check(
              name = s"upstream ${ModelRef.Wire.written(ref.wire)}",
              level = DoctorInfo.Level.Warn,
              detail = s"not in the provider's list of ${ids.length} model(s) — an alias, or a typo?"
            )
        )
        (
          check(
            name = "models listing",
            level = DoctorInfo.Level.Ok,
            detail = s"${ids.length} model(s), free call"
          ) +: upstream,
          ids.map(ref => ModelsInfo.Model.lift.carried(ref.wire))
        )

  private def buildable(ref: ModelRef): DoctorInfo.Check =
    val name = s"model ${ModelRef.Wire.written(ref.wire)}"
    val priced = spending.spending.flatMap(_.billing(ref))
    (priced, clients.client(ref)) match
      case (Right(billing), Right(_)) =>
        val billed = billing match
          case Billing.Plan(_)                                       => "spends a plan"
          case Billing.Metered(_) if billing.paid == Chain.Paid.Free => "free"
          case Billing.Metered(_)                                    => "priced"
        check(name = name, level = DoctorInfo.Level.Ok, detail = s"$billed; its client can be built")
      case (Left(problems), _) => failing(name, problems.head)
      case (_, Left(problems)) => failing(name, problems.head)

  private def global(chains: Vector[(AgentRole, Either[Problems, Chain])]): Vector[DoctorInfo.Check] =
    val budgets = spending.spending.fold(
      problems => problems.toVector.map(problem => failing("spending", problem)),
      _ => Vector.empty
    )
    budgets ++ chains.flatMap {
      case (role, Left(problems)) => problems.toVector.map(problem => failing(s"role ${role.name.shown}", problem))
      case (role, Right(chain)) if chain.models.isEmpty && role != AgentRole.Probe =>
        Vector(
          check(
            name = s"role ${role.name.shown}",
            level = DoctorInfo.Level.Warn,
            detail = s"no model — ${role.name.shown} steps are refused"
          )
        )
      case (_, Right(_)) => Vector.empty
    }

object ProviderControllers:
  def shape: Answer.Shape =
    Answer.Shape(
      Answer.Schema(
        """{"$schema":"https://json-schema.org/draft/2020-12/schema","type":"object","properties":{"citekey":{"type":"string"},"title":{"type":"string"},"year":{"type":"integer","format":"int32"}},"required":["citekey","title"]}"""
      ),
      None
    )

  type Probed = (ToolLoop.Result[ProbeInfo.Answer], Vector[KernelProblem], Int, Vector[ProbeInfo.ToolCall], Usage)

  final case class Subject(citekey: ProbeInfo.Citekey, title: ProbeInfo.Title, year: Option[ProbeInfo.Year])
      derives CanEqual

  trait Subjects extends SharedCapability:
    def subject(citekey: ProbeInfo.Citekey): Either[Problems, Subject]
    def matches(subject: Subject, answer: ProbeInfo.Answer): ProbeInfo.Matches
    def system: Either[Problems, ToolLoop.System]

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(field: Field)
    case ExactTitle
    case NoModel(role: AgentRole)
    case Undefined

    def outcome: Outcome = this match
      case Missing(_) | ExactTitle => Outcome.Usage
      case NoModel(_)              => Outcome.Unavailable
      case Undefined               => Outcome.Fault

  type Field = Field.T
  object Field extends Newtype[String, Pure]:
    private[models] def text(field: Field): String = unwrap(field)

  private type Words = Words.T
  private object Words extends Newtype[String, Pure]:
    private[ProviderControllers] def of(text: String): Words = carry(text)

  private type Amount = Amount.T
  private object Amount extends Newtype[Long, Pure]:
    private[ProviderControllers] def of(count: Long): Amount = carry(count)

  private type Attempt = Attempt.T
  private object Attempt extends Newtype[Int, Pure]:
    private[ProviderControllers] def of(count: Int): Attempt = carry(count)
    private[ProviderControllers] def most(retries: ModelStep.Retries): Int = 1 + unwrap(lift.carried(retries)).max(0)
    private[ProviderControllers] def chars(chars: ModelStep.Chars): Int = unwrap(lift.carried(chars)).max(0)

  private def failed(problems: Problems): Message.Text =
    Message.Text.lift.carried(
      Words.of(problems.toVector.map(problem => ModelWording.line(problem).shown).mkString("; "))
    )

  private def asking(subject: Subject): String =
    s"Call get_source with citekey \"${subject.citekey.shown}\" and section \"summary\", then " +
      "reply with that source's citekey, exact title and publication year."

  def answered(answer: ProbeInfo.Answer, subject: Subject): Vector[KernelProblem] =
    Vector(
      Option.when(answer.citekey.shown.trim.isEmpty)(Problem.Missing(Field("citekey"))),
      Option.when(answer.title.shown.trim.isEmpty)(Problem.ExactTitle),
      Option.when(answer.year.isEmpty && subject.year.isDefined)(Problem.Missing(Field("year")))
    ).flatten

  private def retry(problems: Vector[KernelProblem], previous: Option[Message.Text]): String =
    val points = problems.take(20).map(problem => s"- ${ModelWording.line(problem).shown}").mkString("\n")
    previous.map(Message.Text.written) match
      case None =>
        "\n\nYour previous answer was rejected by validation:\n" + points + "\nAnswer again, fixing every point."
      case Some(answer) =>
        val safe = answer.replace("</previous-answer>", "</ previous-answer>")
        "\n\nYour previous answer, below, was rejected by validation for these points only:\n" + points +
          "\nEverything else in it stands. Do not repeat your lookups: return the same answer with exactly " +
          s"these points fixed.\n\n<previous-answer>\n$safe\n</previous-answer>"

  def whole(offered: Vector[ModelTurn.Offered]): ModelStep =
    ModelStep(Some(ModelStep.Role("probe")), offered.map(_.name), Vector.empty, None, None)

  private def unpicked(passed: Vector[Chain.Passed]): Problems =
    NonEmptyVector
      .from(
        passed.flatMap(entry =>
          entry.why match
            case Chain.Why.Unready(problems)     => problems.toVector
            case Chain.Why.Unavailable(problems) => problems.toVector
            case Chain.Why.Exhausted(problems)   => problems.toVector
            case Chain.Why.PlanOnly              => Vector.empty
        )
      )
      .getOrElse(NonEmptyVector.one(Problem.NoModel(AgentRole.Probe)))

  private def check(name: String, level: DoctorInfo.Level, detail: String): DoctorInfo.Check =
    DoctorInfo.Check(
      DoctorInfo.Name.lift.carried(Words.of(name)),
      level,
      DoctorInfo.Detail.lift.carried(Words.of(detail))
    )

  private def failing(
      name: String,
      problem: KernelProblem,
      level: DoctorInfo.Level = DoctorInfo.Level.Fail
  ): DoctorInfo.Check =
    DoctorInfo.Check(
      DoctorInfo.Name.lift.carried(Words.of(name)),
      level,
      DoctorInfo.Detail.lift.carried(ModelWording.line(problem))
    )

  private def owned(found: ModelClients.Check): DoctorInfo.Check =
    DoctorInfo.Check(
      DoctorInfo.Name.lift.carried(found.name),
      found.level match
        case ModelClients.Check.Level.Ok   => DoctorInfo.Level.Ok
        case ModelClients.Check.Level.Warn => DoctorInfo.Level.Warn
        case ModelClients.Check.Level.Fail => DoctorInfo.Level.Fail
      ,
      DoctorInfo.Detail.lift.carried(found.detail)
    )
