package com.histmersion
package domain.automation.models

import api.automation.models.{ModelsInfo, QuotaInfo}
import api.kernel.problem.Problem as WireProblem
import domain.automation.agents.AgentRole
import domain.kernel.problem.Problem as KernelProblem
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

object ModelWording:
  def problem(problem: ModelClients.Problem): WireProblem = problem match
    case ModelClients.Problem.Unknown(ref, known) =>
      entry(
        WireProblem.Case("UnknownProvider"),
        Line.of(s"${wire(ref)}: no AI provider '${ref.provider.shown}' (one of: ${known.map(_.shown).mkString(", ")})")
      )
    case ModelClients.Problem.SwitchedOff(ref, plugin) =>
      entry(
        WireProblem.Case("SwitchedOff"),
        Line.of(
          s"${wire(ref)}: the ${ref.provider.shown} provider is switched off (histmersion.plugins.${plugin.shown}.enabled = false)"
        )
      )
    case ModelClients.Problem.PlanOutsideLoopback(ref) =>
      entry(
        WireProblem.Case("PersonalPlan"),
        Line.of(
          s"${wire(ref)}: a provider that spends the person's own plan runs only while the server listens on loopback"
        )
      )
    case ModelClients.Problem.Failed(ref, failure) =>
      entry(WireProblem.Case("Failed"), Line.of(s"the call to ${wire(ref)} failed: ${said(ref.provider, failure)}"))
    case ModelClients.Problem.Unready(ref, failure) =>
      entry(WireProblem.Case("Unready"), Line.of(said(ref.provider, failure)))
    case ModelClients.Problem.Limited(ref, retryAfter) =>
      entry(
        WireProblem.Case("Limited"),
        Line.of(
          s"${wire(ref)}: the provider's plan has reached its limit" +
            retryAfter.fold("")(seconds => s"; retry after ${seconds.shown} s")
        )
      )
    case ModelClients.Problem.LimitedUntil(ref, resetsAt) =>
      entry(
        WireProblem.Case("Limited"),
        Line.of(s"${wire(ref)}: the provider's plan has reached its limit; it resets at ${resetsAt.shown} (epoch s)")
      )
    case ModelClients.Problem.Unlisted(provider, failure) =>
      entry(
        WireProblem.Case("Unlisted"),
        Line.of(s"${provider.shown} could not list its models: ${said(provider, failure)}")
      )

  def undecoded(problem: ToolLoop.Problem): WireProblem = problem match
    case ToolLoop.Problem.Undecoded(decoding, ended, began) =>
      val what = decoding match
        case Answer.Decoding.NotSchema              => "the answer is not the JSON the schema asks for"
        case Answer.Decoding.Mismatch(path, reason) =>
          s"the answer does not match the schema at ${path.shown}: ${reason.shown}"
        case Answer.Decoding.NotJson(reason) => s"the answer is not valid JSON: ${reason.shown}"
      entry(
        WireProblem.Case("Undecoded"),
        Line.of(
          what + ended.fold("")(finish => s" (${finished(finish).shown})") +
            began.fold("")(text => s" — the answer began: ${text.shown}")
        )
      )

  def finished(finish: ToolLoop.Finish): WireProblem.Text = finish match
    case ToolLoop.Finish.Answered       => WireProblem.Text("answered")
    case ToolLoop.Finish.IterationLimit => WireProblem.Text("iteration limit")
    case ToolLoop.Finish.TokenLimit     => WireProblem.Text("token limit")
    case ToolLoop.Finish.Forced(reason) => WireProblem.Text.lift.carried(reason)

  def named(ref: ModelRef): WireProblem.Text = WireProblem.Text.lift.carried(Line.of(wire(ref)))

  def spending(problem: Spending.Problem | Admissions.Problem | Misread | ModelPicker.Problem): WireProblem =
    val kind = problem match
      case Spending.Problem.Unpriced(_)             => "Unpriced"
      case Spending.Problem.UnboundedStep(_)        => "UnboundedStep"
      case Spending.Problem.Unreadable(_, _)        => "UnreadableAllowance"
      case Spending.Problem.Unconfigured            => "Unconfigured"
      case Admissions.Problem.Unbounded(_)          => "Unbounded"
      case Admissions.Problem.NotRecovered          => "NotRecovered"
      case Admissions.Problem.Refused(_, _, _, _)   => "OverCap"
      case Misread.Unreadable(_, _, _)              => "Unreadable"
      case Misread.OutOfRange(_, _, _, _)           => "OutOfRange"
      case Misread.Repeated(_, _)                   => "Repeated"
      case Misread.Unknown(_, _, _)                 => "Unknown"
      case ModelPicker.Problem.NoLogin(_, _, _)     => "NoLogin"
      case ModelPicker.Problem.PlanBlocked(_, _, _) => "PlanBlocked"
      case ModelPicker.Problem.Spent(_, _)          => "Spent"
      case ModelPicker.Problem.Cooling(_, _)        => "Cooling"
      case ModelPicker.Problem.Unpicked(_)          => "Unpicked"
    entry(WireProblem.Case.lift.carried(Line.of(kind)), Line.of(said(problem)))

  def refresh(problem: PlanRefresh.Problem): WireProblem =
    entry(WireProblem.Case("NoReader"), Line.of(line(problem).shown))

  def controllers(problem: ModelControllers.Problem): WireProblem = problem match
    case ModelControllers.Problem.UnknownRole(role) =>
      entry(
        WireProblem.Case("UnknownRole"),
        Line.of(s"no step role '${role.shown}' (one of: ${AgentRole.values.map(_.name.shown).mkString(", ")})")
      )
    case ModelControllers.Problem.UnknownPool(pool) =>
      entry(
        WireProblem.Case("UnknownPool"),
        Line.of(s"no plan pool '${pool.shown}' (one of: ${PlanPool.values.map(_.pool.shown).mkString(", ")})")
      )

  def switches(problem: ProviderSwitchControllers.Refused): WireProblem = problem match
    case ProviderSwitchControllers.Refused.UnknownProvider(asked) =>
      entry(
        WireProblem.Case("UnknownProvider"),
        Line.of(s"no AI provider '${asked.shown}': histmersion agent providers lists them")
      )

  def providers(problem: ProviderControllers.Problem): WireProblem = problem match
    case ProviderControllers.Problem.Missing(field) =>
      entry(WireProblem.Case("Missing"), Line.of(s"${ProviderControllers.Field.text(field)} is required"))
    case ProviderControllers.Problem.ExactTitle =>
      entry(
        WireProblem.Case("ExactTitle"),
        Line.of("title: it is empty — copy the source's exact title from get_source")
      )
    case ProviderControllers.Problem.NoModel(role) =>
      entry(WireProblem.Case("NoModel"), Line.of(s"no model of the ${role.name.shown} role's chain can be used"))
    case ProviderControllers.Problem.Undefined =>
      entry(WireProblem.Case("Undefined"), Line.of("the probe's agent definition is not among the bundled ones"))

  def line(problem: KernelProblem): ModelsInfo.Why =
    val text = problem match
      case known: (Spending.Problem | Admissions.Problem | Misread | ModelPicker.Problem) => said(known)
      case model: ModelClients.Problem        => this.problem(model).text.shown
      case PlanRefresh.Problem.NoReader(pool) =>
        s"no runtime plugin reads the ${pool.title.shown}'s windows"
      case undecoded: ToolLoop.Problem        => this.undecoded(undecoded).text.shown
      case asked: ProviderControllers.Problem => providers(asked).text.shown
      case other                              => s"refused (${other.outcome.toString})"
    ModelsInfo.Why.lift.carried(Line.of(text))

  def note(note: PlanStanding.Note): ModelsInfo.Why = note match
    case PlanStanding.Note.NoReading => why("no reading yet: unknown until a run reads it")
    case PlanStanding.Note.Stale     => why("the last reading is stale")

  def blocked(blocked: PlanStanding.Why): ModelsInfo.Why = blocked match
    case PlanStanding.Why.Held            => why("held: a person paused all agent use of this plan")
    case PlanStanding.Why.Refused(reason) => why(reason.shown)
    case PlanStanding.Why.Window(PlanStanding.Blocking.Rejected(kind)) =>
      why(s"${kind.shown}: the provider refuses it")
    case PlanStanding.Why.Window(PlanStanding.Blocking.Below(kind, left, floor)) =>
      why(s"${kind.shown}: ${percent(left)}% left, floor ${PlanFloors.Floor.percent(floor).toString}%")
    case PlanStanding.Why.Window(PlanStanding.Blocking.StaleBelow(kind, left, floor, margin)) =>
      why(
        s"${kind.shown}: ${percent(left)}% left when last read, floor ${PlanFloors.Floor.percent(floor).toString}% " +
          s"(+${PlanFloors.Floor.percent(margin).toString} while the reading is stale)"
      )

  def attempt(attempt: PlanPoolService.Attempt): ModelsInfo.Why =
    val mode = attempt.mode match
      case PlanPoolService.Mode.Probe     => "probe"
      case PlanPoolService.Mode.AppServer => "app-server"
    val result = attempt.result match
      case PlanPoolService.Result.Read   => "read"
      case PlanPoolService.Result.Failed => "failed"
    why(s"${Spend.At.instant(attempt.at).toString} $mode $result: ${attempt.detail.shown}")

  def cooling: ModelsInfo.Why = why("it reported its usage limit")

  def refreshed(outcome: PlanRefresh.Outcome): ModelsInfo.Why = outcome match
    case PlanRefresh.Outcome.Read(readings)   => why(s"read ${readings.length.toString} window(s)")
    case PlanRefresh.Outcome.Failed(problems) =>
      why(s"failed: ${problems.toVector.map(problem => line(problem).shown).mkString("; ")}")
    case PlanRefresh.Outcome.Skipped(PlanRefresh.Skip.Off)       => why("refresh is off for this pool")
    case PlanRefresh.Outcome.Skipped(PlanRefresh.Skip.NoLogin)   => why("no login")
    case PlanRefresh.Outcome.Skipped(PlanRefresh.Skip.Decides)   => why("the reading decides by itself")
    case PlanRefresh.Outcome.Skipped(PlanRefresh.Skip.Throttled) =>
      why("a fresh reading was taken (or tried) less than stale-minutes ago")

  def source(source: PlanReading.Source): QuotaInfo.Source =
    val word = source match
      case PlanReading.Source.Run         => "run"
      case PlanReading.Source.Mod         => "mod"
      case PlanReading.Source.Interactive => "interactive"
      case PlanReading.Source.AppServer   => "app-server"
      case PlanReading.Source.Limit       => "limit"
      case PlanReading.Source.Probe       => "probe"
    QuotaInfo.Source.lift.carried(Line.of(word))

  def limit(limit: Limit): ModelsInfo.Limit =
    ModelsInfo.Limit.lift.carried(
      Line.of(
        s"${Limit.Amount.value(limit.amount).bigDecimal.stripTrailingZeros.toPlainString} " +
          s"${Measure.word(limit.measure)}/${limit.window.text.shown}"
      )
    )

  private def why(text: String): ModelsInfo.Why = ModelsInfo.Why.lift.carried(Line.of(text))

  private def percent(value: BigDecimal): String =
    value.setScale(1, BigDecimal.RoundingMode.HALF_UP).bigDecimal.stripTrailingZeros.toPlainString

  private def said(problem: Spending.Problem | Admissions.Problem | Misread | ModelPicker.Problem): String =
    problem match
      case Spending.Problem.Unpriced(ref) =>
        s"${wire(ref)} is metered and has no price (histmersion.agents.prices); an unpriced model is refused"
      case Spending.Problem.UnboundedStep(ref) =>
        s"${wire(ref)} is a command-line runtime on a metered key: it enforces no total, so no bound can be reserved"
      case Spending.Problem.Unreadable(ref, target) =>
        s"${wire(ref)} is covered by the saved allowance '${target.shown}', which no longer reads"
      case Spending.Problem.Unconfigured     => "model spending is not configured on this server"
      case Admissions.Problem.Unbounded(cap) => s"${cap.shown}: the call has no bound to reserve"
      case Admissions.Problem.NotRecovered   => "model spending has not recovered from the restored database"
      case Admissions.Problem.Refused(cap, measure, bound, available) =>
        s"${cap.shown}: the call needs ${units(measure, bound)} and ${units(measure, available)} is left"
      case Misread.Unreadable(what, text, examples) =>
        s"${word(what)} '${text.shown}' does not read (like ${examples.map(_.shown).mkString(", ")})"
      case Misread.OutOfRange(what, text, low, high) =>
        s"${word(what)} '${text.shown}' is out of range" +
          low.fold("")(bound => s", at least ${bound.shown}") + high.fold("")(bound => s", at most ${bound.shown}")
      case Misread.Repeated(what, text)       => s"${word(what)} '${text.shown}' is given twice"
      case Misread.Unknown(what, text, known) =>
        s"no ${word(what)} '${text.shown}' (one of: ${known.map(_.shown).mkString(", ")})"
      case ModelPicker.Problem.NoLogin(ref, pool, reason) =>
        s"${wire(ref)}: the ${pool.title.shown} has no login: ${reason.shown}"
      case ModelPicker.Problem.PlanBlocked(ref, pool, reasons) =>
        s"${wire(ref)}: the ${pool.title.shown} is blocked: " +
          reasons.map(reason => blocked(reason).shown).mkString("; ")
      case ModelPicker.Problem.Spent(ref, exhaustion) =>
        val reason = exhaustion.allowance match
          case None          => s"${exhaustion.standing.cap.key.shown} is spent"
          case Some(covered) =>
            val limit = covered.limit
            val amount = Limit.Amount.value(limit.amount)
            val reserve = amount * Allowance.Reserve.percent(covered.reserve) / 100
            val used = Measure.amount(limit.measure, Admissions.Units.count(exhaustion.standing.settled))
            val held = Measure.amount(limit.measure, Admissions.Units.count(exhaustion.standing.reserved))
            val reserved = if held > 0 then s", ${measured(limit.measure, held)} held" else ""
            val declared = limit.measure match
              case Measure.Tokens => measured(limit.measure, amount)
              case Measure.Usd    => amount.bigDecimal.stripTrailingZeros.toPlainString
            s"below its allowance: $declared ${Measure.word(limit.measure)}/${limit.window.text.shown} " +
              s"(${measured(limit.measure, used)} used, reserve ${measured(limit.measure, reserve)}$reserved)"
        s"${wire(ref)}: $reason"
      case ModelPicker.Problem.Cooling(ref, until) =>
        s"${wire(ref)}: ${cooling.shown}; skipped until ${Spend.At.instant(until).toString}"
      case ModelPicker.Problem.Unpicked(ref) => s"${wire(ref)} is not in the chain"

  private def units(measure: Measure, units: Admissions.Units): String =
    val amount = Measure.amount(measure, Admissions.Units.count(units)).bigDecimal.stripTrailingZeros.toPlainString
    s"$amount ${Measure.word(measure)}"

  private def measured(measure: Measure, amount: BigDecimal): String = measure match
    case Measure.Usd =>
      amount.setScale(4, BigDecimal.RoundingMode.HALF_UP).bigDecimal.stripTrailingZeros.toPlainString + " USD"
    case Measure.Tokens =>
      @tailrec def prefix(value: BigDecimal, remaining: List[String], suffix: String): String = remaining match
        case next :: rest if value > 0 && (value / 1000).isWhole => prefix(value / 1000, rest, next)
        case _ => value.bigDecimal.stripTrailingZeros.toPlainString + suffix
      prefix(amount.setScale(0, BigDecimal.RoundingMode.HALF_UP), List("k", "M", "G"), "")

  private def word(what: Misread.What): String = what match
    case Misread.What.Model     => "the model"
    case Misread.What.Limit     => "the limit"
    case Misread.What.Amount    => "the amount"
    case Misread.What.Measure   => "the measure"
    case Misread.What.Window    => "the window"
    case Misread.What.Target    => "the target"
    case Misread.What.Reserve   => "the reserve"
    case Misread.What.Allowance => "the allowance"
    case Misread.What.Price     => "the price"
    case Misread.What.Floor     => "the floor"
    case Misread.What.Pool      => "the pool"

  private def wire(ref: ModelRef): String = s"${ref.provider.shown}:${ref.model.shown}"

  private def said(provider: ModelRef.Provider, failure: ModelClients.Failure): String = failure match
    case ModelClients.Failure.Unset(setting)                => s"histmersion.${setting.shown} is not set"
    case ModelClients.Failure.Unusable(setting, reason)     => s"histmersion.${setting.shown} ${reason.shown}"
    case ModelClients.Failure.Unsupported(reason)           => reason.shown
    case ModelClients.Failure.Answered(url, status, reason) =>
      s"${provider.shown} answered HTTP ${status.shown} at ${url.shown} — ${reason.shown.take(saidChars)}"
    case ModelClients.Failure.Unreadable(url, reason) =>
      s"${provider.shown}'s answer at ${url.shown} is not JSON — ${reason.shown}"
    case ModelClients.Failure.Unreachable(url, reason) => s"cannot reach ${url.shown} — ${reason.shown}"
    case ModelClients.Failure.Ungranted(url)           =>
      s"${url.shown} is outside the plugin's granted endpoints; nothing was sent"
    case ModelClients.Failure.UngrantedCommand(setting) =>
      s"histmersion.${setting.shown} names no program the plugin's commands grant lists; nothing was started"
    case ModelClients.Failure.Unlaunched(setting, reason) =>
      s"cannot run the program histmersion.${setting.shown} names — ${reason.shown}"
    case ModelClients.Failure.Overran(setting, seconds) =>
      s"the program histmersion.${setting.shown} names did not finish within ${seconds.shown} s"

  private def saidChars: Int = 200

  private def entry(kind: WireProblem.Case, line: Line): WireProblem =
    WireProblem(WireProblem.Group("model"), kind, WireProblem.Text.lift.carried(line))

  private type Line = Line.T
  private object Line extends Newtype[String, Pure]:
    private[ModelWording] def of(text: String): T = carry(text)
