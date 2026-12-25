package com.histmersion
package web.automation

import api.automation.models.{ModelOperations, ModelsInfo, QuotaInfo}
import api.kernel.operation.Permission
import api.kernel.style.{Class, Token}
import kernel.boundary.dom.DomValue
import kernel.boundary.dom.DomValue.writeProperty
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.{Classes, Confirmation}
import web.kernel.request.{Fetcher, Request}
import web.research.Research

import com.raquo.laminar.api.L.*

final class ModelsView(transport: Fetcher):
  def element(held: Entitlements): HtmlElement =
    held.allowed[Permission.SettingsRead].fold(ModelsView.refused) { allowed =>
      given Allowed[Permission.SettingsRead] = allowed
      val models = Request.of(ModelOperations, ModelOperations.Models, transport)
      val quota = Request.of(ModelOperations, ModelOperations.Quota, transport)
      def load(): Unit =
        models.run(())
        quota.run(())
      val writer = held.allowed[Permission.SettingsWrite]
      sectionTag(
        Classes.of(Class.ResearchPane),
        h2(Classes.of(Class.PanelTitle), "AI models and limits"),
        div(Classes.of(Class.Toolbar), Research.button("Refresh", () => load())),
        p(
          Classes.bound(models.state.map(Sidebar.statusClasses)),
          role := "status",
          child.text <-- models.state.map(Sidebar.line[ModelsInfo](_ => ""))
        ),
        child <-- models.state.map(_.shown).distinct.map(_.fold(emptyNode)(info => body(info, writer, () => load()))),
        h3("Subscription plans"),
        p(
          Classes.bound(quota.state.map(Sidebar.statusClasses)),
          child.text <-- quota.state.map(Sidebar.line[QuotaInfo](ModelsView.planLine))
        ),
        child <-- quota.state.map(_.shown).distinct.map(_.fold(emptyNode)(plans)),
        onMountCallback(_ => load())
      )
    }

  private def body(
      info: ModelsInfo,
      writer: Option[Allowed[Permission.SettingsWrite]],
      changed: () => Unit
  ): HtmlElement =
    div(
      h3("Model chains, by step role"),
      info.roles.map(chain => chainBlock(chain, writer, changed)),
      h3("Allowances"),
      if info.allowances.isEmpty then p(Classes.of(Class.Muted), "No allowances.")
      else
        table(
          Classes.of(Class.DataTable),
          thead(tr(th("For"), th("Limits"), th("Reserve"), th("From"), th(""))),
          tbody(
            info.allowances.map(allowance =>
              tr(
                td(ModelsView.written(allowance.target)),
                td(ModelsView.limitsLine(allowance)),
                td(ModelsView.written(allowance.reservePct), "%"),
                td(ModelsView.source(allowance.source)),
                td(writer.fold(emptyNode)(write => removeAllowance(allowance.target, write, changed)))
              )
            )
          )
        )
      ,
      writer.fold(emptyNode)(write => allowanceForm(write, changed))
    )

  private def chainBlock(
      chain: ModelsInfo.RoleChain,
      writer: Option[Allowed[Permission.SettingsWrite]],
      changed: () => Unit
  ): HtmlElement =
    div(
      Classes.of(Class.Card),
      div(
        Classes.of(Class.CardHead),
        h2(ModelsView.written(chain.role)),
        span(Classes.of(Class.Muted), ModelsView.chainLine(chain))
      ),
      chain.problems.map(problem =>
        p(Classes.of(Class.CardRow, Class.Status, Class.StatusFailed), ModelsView.written(problem))
      ),
      chain.models.map(entry =>
        div(
          Classes.of(Class.CardRow),
          span(
            Classes.of(Class.JobState, ModelsView.standingClass(entry.standing)),
            ModelsView.standing(entry.standing)
          ),
          " ",
          strong(ModelsView.written(entry.model)),
          entry.freesAt.map(at => span(Classes.of(Class.Muted), s" · frees at ${ModelsView.written(at)}")),
          if entry.why.isEmpty then emptyNode
          else span(Classes.of(Class.Muted), s" · ${entry.why.map(ModelsView.written(_)).mkString("; ")}")
        )
      ),
      writer.fold(emptyNode)(write => chainForm(chain, write, changed))
    )

  private def chainForm(
      chain: ModelsInfo.RoleChain,
      allowed: Allowed[Permission.SettingsWrite],
      changed: () => Unit
  ): HtmlElement =
    given Allowed[Permission.SettingsWrite] = allowed
    val set = Request.of(ModelOperations, ModelOperations.SetChain, transport)
    val reset = Request.of(ModelOperations, ModelOperations.ResetChain, transport)
    val typed = Var(ModelsView.chainText(chain))
    div(
      Classes.of(Class.CardRow, Class.Toolbar),
      input(
        Classes.of(Class.Field),
        aria.label := s"Model chain of ${ModelsView.written(chain.role)}",
        placeholder := "model-a > model-b",
        controlled(value <-- typed.signal, onInput.mapToValue --> typed.writer)
      ),
      Research.button(
        "Save chain",
        () => set.run((chain.role, ModelsInfo.ChainSet(ModelsView.chainInput(typed.now()))))
      ),
      if chain.source == ModelsInfo.Source.Saved then
        Confirmation(
          action = "Use the configured chain",
          question = "Forget the saved chain of this role?",
          act = () => reset.run(chain.role)
        ).element
      else emptyNode,
      Research.status(set, (_: ModelsInfo.RoleChain) => "Chain saved."),
      Research.status(reset, (_: ModelsInfo.RoleChain) => "Configured chain in use."),
      Research.after(set, (_: ModelsInfo.RoleChain) => changed()),
      Research.after(reset, (_: ModelsInfo.RoleChain) => changed())
    )

  private def removeAllowance(
      target: ModelsInfo.Target,
      allowed: Allowed[Permission.SettingsWrite],
      changed: () => Unit
  ): HtmlElement =
    given Allowed[Permission.SettingsWrite] = allowed
    val request = Request.of(ModelOperations, ModelOperations.RemoveAllowance, transport)
    span(
      Confirmation(
        action = "Remove",
        question = "Remove this saved allowance?",
        act = () => request.run(target)
      ).element,
      Research.after(request, (_: ModelsInfo.Removed) => changed()),
      child <-- request.state
        .map(RunControls.refused)
        .distinct
        .map(_.fold(emptyNode)(reason => span(Classes.of(Class.Status, Class.StatusFailed), reason)))
    )

  private def allowanceForm(allowed: Allowed[Permission.SettingsWrite], changed: () => Unit): HtmlElement =
    given Allowed[Permission.SettingsWrite] = allowed
    val request = Request.of(ModelOperations, ModelOperations.SetAllowance, transport)
    val target = Var(ModelsInfo.Target(""))
    val limits = Var("")
    val reserve = Var("")
    detailsTag(
      Classes.of(Class.ResearchForm),
      summaryTag("Set an allowance"),
      Research.field(target, "Model, provider or pool"),
      input(
        Classes.of(Class.Field),
        aria.label := "Limits",
        placeholder := "2M tokens/5h, 5 usd/day",
        controlled(value <-- limits.signal, onInput.mapToValue --> limits.writer)
      ),
      input(
        Classes.of(Class.Field),
        aria.label := "Reserve percent",
        placeholder := "Reserve %",
        controlled(value <-- reserve.signal, onInput.mapToValue --> reserve.writer)
      ),
      Research.button(
        "Save allowance",
        () =>
          request.run(
            ModelsInfo.AllowanceSet(
              target = target.now(),
              limits = ModelsView.limitsInput(limits.now()),
              reservePct = RunSelection.entry[ModelsInfo.Reserve](reserve.now().trim)
            )
          )
      ),
      Research.status(request, (_: ModelsInfo.AllowanceStatus) => "Allowance saved."),
      Research.after(request, (_: ModelsInfo.AllowanceStatus) => changed())
    )

  private def plans(info: QuotaInfo): HtmlElement =
    div(
      info.plans.map(pool =>
        div(
          Classes.of(Class.Card),
          div(
            Classes.of(Class.CardHead),
            h2(ModelsView.written(pool.title)),
            span(Classes.of(Class.JobState, ModelsView.usableClass(pool.usable)), ModelsView.usable(pool)),
            span(Classes.of(Class.Muted), ModelsView.written(pool.pool))
          ),
          pool.reasons.map(reason => p(Classes.of(Class.CardRow, Class.Muted), ModelsView.written(reason))),
          pool.windows.map(window =>
            div(
              Classes.of(Class.CardRow),
              p(ModelsView.windowLine(window)),
              div(
                Classes.of(Class.Meter),
                role := "meter",
                aria.label := s"${ModelsView.written(window.kind)}: ${ModelsView.written(window.usedPct)}% used",
                onMountCallback(ctx => ctx.thisNode.ref.writeProperty(s"--${Token.MeterFill.name}", window.usedPct)),
                i()
              )
            )
          )
        )
      )
    )

object ModelsView:
  def written[A](value: A)(using dom: DomValue[A]): String = dom.write(value)

  def refused: HtmlElement =
    p(Classes.of(Class.Status, Class.StatusFailed), "Reading the AI models is not permitted.")

  def source(found: ModelsInfo.Source): String = found match
    case ModelsInfo.Source.Config => "configuration"
    case ModelsInfo.Source.Saved  => "saved here"

  def standing(found: ModelsInfo.Standing): String = found match
    case ModelsInfo.Standing.Usable      => "usable"
    case ModelsInfo.Standing.Unready     => "not ready"
    case ModelsInfo.Standing.Unavailable => "unavailable"
    case ModelsInfo.Standing.Exhausted   => "spent"

  def standingClass(found: ModelsInfo.Standing): Class = found match
    case ModelsInfo.Standing.Usable      => Class.StateDone
    case ModelsInfo.Standing.Unready     => Class.StateQueued
    case ModelsInfo.Standing.Unavailable => Class.StateMajorsOpen
    case ModelsInfo.Standing.Exhausted   => Class.StateStopped

  def chainLine(chain: ModelsInfo.RoleChain): String =
    val active = chain.active.fold("no usable model")(model => s"uses ${written(model)}")
    val paid = chain.fallthrough match
      case ModelsInfo.Fallthrough.Allowed => "may fall through to a paid key"
      case ModelsInfo.Fallthrough.Refused => "never falls through to a paid key"
    s"$active · ${source(chain.source)} · $paid"

  def chainText(chain: ModelsInfo.RoleChain): String = chain.models.map(entry => written(entry.model)).mkString(" > ")

  def chainInput(typed: String): Vector[ModelsInfo.Model] =
    typed
      .split("[>,]")
      .toVector
      .map(_.trim)
      .filter(_.nonEmpty)
      .flatMap(text => summon[DomValue[ModelsInfo.Model]].read(text).toOption)

  def limitsInput(typed: String): Vector[ModelsInfo.Limit] =
    typed
      .split(",")
      .toVector
      .map(_.trim)
      .filter(_.nonEmpty)
      .flatMap(text => summon[DomValue[ModelsInfo.Limit]].read(text).toOption)

  def limitsLine(allowance: ModelsInfo.AllowanceStatus): String = allowance.readable match
    case ModelsInfo.Readable.Readable   => allowance.limits.map(written(_)).mkString(", ")
    case ModelsInfo.Readable.Unreadable => "unreadable"

  def usable(pool: QuotaInfo.PoolStatus): String = pool.usable match
    case QuotaInfo.Usable.Usable  => if pool.held == QuotaInfo.Held.Held then "usable, held" else "usable"
    case QuotaInfo.Usable.Blocked => pool.until.fold("blocked")(at => s"blocked until ${written(at)}")

  def usableClass(found: QuotaInfo.Usable): Class = found match
    case QuotaInfo.Usable.Usable  => Class.StateDone
    case QuotaInfo.Usable.Blocked => Class.StateStopped

  def windowLine(window: QuotaInfo.WindowStatus): String =
    val stale = window.staleness match
      case QuotaInfo.Staleness.Fresh => ""
      case QuotaInfo.Staleness.Stale => " · an old reading"
    s"${written(window.kind)}: ${written(window.leftPct)}% left" +
      window.resetsAt.fold("")(at => s" · resets ${written(at)}") + stale +
      window.why.fold("")(why => s" · ${written(why)}")

  def planLine(info: QuotaInfo): String =
    if info.plans.isEmpty then "No subscription plan reports its limits." else ""
