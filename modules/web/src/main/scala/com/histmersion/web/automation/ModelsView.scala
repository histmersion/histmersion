package com.histmersion
package web.automation

import api.automation.models.{DoctorInfo, ModelOperations, ModelsInfo, ProvidersInfo, QuotaInfo}
import api.kernel.operation.Permission
import api.kernel.style.{Class, Token}
import kernel.boundary.dom.{DomText, DomValue}
import kernel.boundary.dom.DomValue.writeProperty
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.{Classes, Confirmation}
import web.kernel.request.{Fetcher, Loaded, Request}
import web.research.Research
import web.time.Ago

import com.raquo.laminar.api.L.{button as buttonTag, form as formTag, *}

import java.time.{Clock, Duration, Instant}
import java.util.Locale

final class ModelsView(transport: Fetcher, clock: Clock):
  def element(held: Entitlements): HtmlElement =
    held.allowed[Permission.SettingsRead].fold(ModelsView.refused) { allowed =>
      given Allowed[Permission.SettingsRead] = allowed
      val models = Request.of(ModelOperations, ModelOperations.Models, transport)
      val quota = Request.of(ModelOperations, ModelOperations.Quota, transport)
      val doctor = Request.of(ModelOperations, ModelOperations.Doctor, transport)
      val providers = Request.of(ModelOperations, ModelOperations.Providers, transport)
      def load(): Unit =
        models.run(())
        quota.run(())
        providers.run(())
      val writer = held.allowed[Permission.SettingsWrite]
      sectionTag(
        Classes.of(Class.ResearchPane, Class.ModelsPane),
        h1(Classes.of(Class.PageTitle), "AI models and limits"),
        div(
          Classes.of(Class.Toolbar),
          Research.button("Refresh", () => load()),
          buttonTag(
            typ := "button",
            Classes.of(Class.Btn),
            title := "Keys, the free model listing, prices, the command-line runtimes and their logins — nothing is spent",
            disabled <-- doctor.state.map(ModelsView.busy),
            "Check providers",
            onClick --> (_ => doctor.run(None))
          )
        ),
        p(
          Classes.bound(models.state.map(Sidebar.statusClasses)),
          role := "status",
          child.text <-- models.state.map(Sidebar.line[ModelsInfo](_ => ""))
        ),
        p(
          Classes.bound(doctor.state.map(Sidebar.statusClasses)),
          child.text <-- doctor.state.map(Sidebar.line[DoctorInfo](_ => ""))
        ),
        child <-- doctor.state.map(_.shown).distinct.map(_.fold(emptyNode)(ModelsView.doctorBlock)),
        switching(
          providers,
          held,
          () =>
            models.run(())
            quota.run(())
        ),
        p(
          Classes.bound(quota.state.map(Sidebar.statusClasses)),
          child.text <-- quota.state.map(Sidebar.line[QuotaInfo](_ => ""))
        ),
        child <-- quota.state.map(_.shown).distinct.map(_.fold(emptyNode)(info => plans(info, writer, () => load()))),
        child <-- models.state.map(_.shown).distinct.map(_.fold(emptyNode)(info => body(info, writer, () => load()))),
        onMountCallback(_ => load())
      )
    }

  private def switching(
      providers: Request[Unit, ProvidersInfo],
      held: Entitlements,
      changed: () => Unit
  ): HtmlElement =
    val shown = Var(Option.empty[ProvidersInfo])
    val admin = held.allowed[Permission.SettingsAdmin]
    val switch = admin.map { allowed =>
      given Allowed[Permission.SettingsAdmin] = allowed
      Request.of(ModelOperations, ModelOperations.SwitchProvider, transport)
    }
    div(
      providers.state.map(_.shown).changes --> (found => if found.isDefined then shown.set(found)),
      switch.fold(emptyMod)(request =>
        request.state.map(_.shown).changes --> { found =>
          if found.isDefined then
            shown.set(found)
            changed()
        }
      ),
      h4("AI providers"),
      child <-- shown.signal.distinct.map(_.fold(emptyNode) { info =>
        div(
          info.changes.map(change => p(Classes.of(Class.Muted), ModelsView.written(change))),
          table(
            Classes.of(Class.DataTable),
            thead(tr(th("provider"), th("state"), th(""))),
            tbody(
              info.providers.map(provider =>
                tr(
                  td(s"${ModelsView.written(provider.title)} (${ModelsView.written(provider.provider)})"),
                  td(ModelsView.providerState(provider)),
                  td(switch.fold(emptyNode)(request => ModelsView.toggle(info, provider, request)))
                )
              )
            )
          ),
          h4("Who runs each role"),
          table(
            Classes.of(Class.DataTable),
            thead(tr(th("role"), th("runs"), th("not ready"))),
            tbody(
              info.roles.map(role =>
                tr(
                  td(ModelsView.written(role.role)),
                  td(ModelsView.roleStanding(role)),
                  td(role.notReady.map(found => div(ModelsView.notReadyLine(found))))
                )
              )
            )
          )
        )
      }),
      switch.fold(emptyNode)(request =>
        child <-- request.state
          .map(RunControls.refused)
          .distinct
          .map(_.fold(emptyNode)(reason => p(Classes.of(Class.Status, Class.StatusFailed), reason)))
      )
    )

  private def body(
      info: ModelsInfo,
      writer: Option[Allowed[Permission.SettingsWrite]],
      changed: () => Unit
  ): HtmlElement =
    val problems = info.roles.flatMap(chain => chain.problems.map(problem => (chain.role, problem)))
    div(
      h4("Model chains"),
      p(
        Classes.of(Class.Muted),
        "Each role tries its models in order and uses the first with allowance left; " +
          "when none has, a run pauses and resumes by itself once a window frees."
      ),
      div(
        Classes.of(Class.ModelsChainsWrap),
        table(
          Classes.of(Class.ModelsChains),
          thead(tr(th("role"), th("chain (tried in order)"), th("next call"), th("from"))),
          tbody(info.roles.map(chain => chainRow(chain, writer, changed)))
        )
      ),
      h4("Allowances"),
      p(
        Classes.of(Class.Muted),
        "Per model, or per provider (provider:*): tokens or USD per rolling window, and a reserve " +
          "below which the model is passed over."
      ),
      if info.allowances.isEmpty then
        p(Classes.of(Class.Muted), "No allowance: every model may be used up to the runs' and the day's budgets.")
      else
        ul(Classes.of(Class.AllowanceList), info.allowances.map(allowance => allowanceRow(allowance, writer, changed)))
      ,
      writer.fold(emptyNode)(write => allowanceForm(None, write, changed)),
      if problems.isEmpty then emptyNode
      else
        div(
          Classes.of(Class.ModelsProblems),
          h4("Problems"),
          ul(problems.map((role, problem) => li(s"${ModelsView.roleName(role)}: ${ModelsView.written(problem)}")))
        )
    )

  private def chainRow(
      chain: ModelsInfo.RoleChain,
      writer: Option[Allowed[Permission.SettingsWrite]],
      changed: () => Unit
  ): HtmlElement =
    val editing = Var(false)
    tr(
      td(ModelsView.roleName(chain.role)),
      td(
        if chain.models.isEmpty then span(Classes.of(Class.Muted), "no model")
        else
          span(
            Classes.of(Class.Chain),
            chain.models.zipWithIndex.flatMap { (entry, index) =>
              Option.when(index > 0)(span(Classes.of(Class.ChainSep), " → ")).toList :+
                span(
                  Classes.of(Class.ChainEntry, ModelsView.entryClass(entry.standing)),
                  title := ModelsView.entryTitle(entry),
                  ModelsView.written(entry.model),
                  entry.freesAt.map(at => span(Classes.of(Class.Muted), s" until ${ModelsView.written(at)}"))
                )
            }
          )
        ,
        writer.fold(emptyNode)(write =>
          span(
            " ",
            child <-- editing.signal.map(open =>
              if open then chainForm(chain, write, close = () => editing.set(false), changed = changed)
              else
                span(
                  buttonTag(
                    typ := "button",
                    Classes.of(Class.Btn, Class.BtnBare, Class.BtnSm),
                    aria.label := s"Edit the chain of ${ModelsView.roleName(chain.role)}",
                    "edit",
                    onClick --> (_ => editing.set(true))
                  ),
                  if chain.source == ModelsInfo.Source.Saved then resetChain(chain, write, changed) else emptyNode
                )
            )
          )
        )
      ),
      td(chain.active.fold(if chain.models.isEmpty then "—" else "none: would pause")(ModelsView.written(_))),
      td(Classes.of(Class.Muted), ModelsView.source(chain.source))
    )

  private def chainForm(
      chain: ModelsInfo.RoleChain,
      allowed: Allowed[Permission.SettingsWrite],
      close: () => Unit,
      changed: () => Unit
  ): HtmlElement =
    given Allowed[Permission.SettingsWrite] = allowed
    val set = Request.of(ModelOperations, ModelOperations.SetChain, transport)
    val typed = Var(ModelsView.chainText(chain))
    formTag(
      Classes.of(Class.Toolbar, Class.ChainForm),
      input(
        Classes.of(Class.Field),
        aria.label := s"Model chain of ${ModelsView.roleName(chain.role)}",
        placeholder := "claude-code:sonnet > anthropic:claude-sonnet-4-5 > local:qwen3",
        controlled(value <-- typed.signal, onInput.mapToValue --> typed.writer)
      ),
      buttonTag(typ := "submit", Classes.of(Class.Btn, Class.BtnPrimary, Class.BtnSm), "save"),
      buttonTag(typ := "button", Classes.of(Class.Btn, Class.BtnSm), "cancel", onClick --> (_ => close())),
      onSubmit.preventDefault --> (_ => set.run((chain.role, ModelsInfo.ChainSet(ModelsView.chainInput(typed.now()))))),
      child <-- set.state
        .map(RunControls.refused)
        .distinct
        .map(_.fold(emptyNode)(reason => span(Classes.of(Class.Status, Class.StatusFailed), reason))),
      Research.after(
        set,
        (_: ModelsInfo.RoleChain) =>
          close()
          changed()
      )
    )

  private def resetChain(
      chain: ModelsInfo.RoleChain,
      allowed: Allowed[Permission.SettingsWrite],
      changed: () => Unit
  ): HtmlElement =
    given Allowed[Permission.SettingsWrite] = allowed
    val reset = Request.of(ModelOperations, ModelOperations.ResetChain, transport)
    span(
      " · ",
      buttonTag(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnBare, Class.BtnSm),
        title := "back to the server's config",
        aria.label := s"Reset the chain of ${ModelsView.roleName(chain.role)}",
        "reset",
        onClick --> (_ => reset.run(chain.role))
      ),
      Research.after(reset, (_: ModelsInfo.RoleChain) => changed())
    )

  private def allowanceRow(
      allowance: ModelsInfo.AllowanceStatus,
      writer: Option[Allowed[Permission.SettingsWrite]],
      changed: () => Unit
  ): HtmlElement =
    li(
      Classes.of(Class.Allowance),
      ModelsView.allowanceClass(allowance).fold(emptyMod)(state => Classes.of(state)),
      div(
        Classes.of(Class.AllowanceHead),
        code(ModelsView.written(allowance.target)),
        span(Classes.of(Class.Muted), ModelsView.allowanceLine(allowance)),
        allowance.usable.fold(emptyNode) {
          case ModelsInfo.Usability.Usable   => span(Classes.of(Class.Muted), " · has headroom")
          case ModelsInfo.Usability.Unusable => span(Classes.of(Class.RunPaused), ModelsView.belowReserve(allowance))
        },
        writer.fold(emptyNode)(write =>
          if allowance.source == ModelsInfo.Source.Saved then removeAllowance(allowance.target, write, changed)
          else emptyNode
        )
      ),
      allowance.readable match
        case ModelsInfo.Readable.Readable if allowance.usage.nonEmpty => allowance.usage.map(useRow)
        case ModelsInfo.Readable.Readable                             =>
          allowance.limits.map(limit =>
            div(
              Classes.of(Class.AllowanceLimit),
              span(Classes.of(Class.AllowanceName), title := ModelsView.written(limit), ModelsView.limitWindow(limit)),
              span(Classes.of(Class.Muted), ModelsView.written(limit))
            )
          )
        case ModelsInfo.Readable.Unreadable =>
          Vector(div(Classes.of(Class.Muted), "These limits cannot be read; set them again."))
      ,
      writer.fold(emptyNode)(write => allowanceForm(Some(allowance), write, changed))
    )

  private def useRow(use: ModelsInfo.LimitUse): HtmlElement =
    val used = ModelsView.usedPct(use)
    div(
      Classes.of(Class.AllowanceLimit),
      span(Classes.of(Class.AllowanceName), title := ModelsView.written(use.limit), ModelsView.limitWindow(use.limit)),
      div(
        Classes.of(Class.AllowanceBar, Class.PlanBar),
        Classes.when(Val(use.usable == ModelsInfo.Usability.Unusable), Class.IsOver),
        role := "img",
        aria.label := s"$used % used",
        onMountCallback(ctx =>
          summon[DomValue[QuotaInfo.Percent]]
            .read(used.toString)
            .foreach(share => ctx.thisNode.ref.writeProperty(s"--${Token.PlanUsed.name}", share))
        )
      ),
      span(Classes.of(Class.Muted), ModelsView.useLine(use))
    )

  private def removeAllowance(
      target: ModelsInfo.Target,
      allowed: Allowed[Permission.SettingsWrite],
      changed: () => Unit
  ): HtmlElement =
    given Allowed[Permission.SettingsWrite] = allowed
    val request = Request.of(ModelOperations, ModelOperations.RemoveAllowance, transport)
    span(
      " · ",
      Confirmation(
        action = "remove",
        question = "Remove this saved allowance?",
        act = () => request.run(target)
      ).element,
      Research.after(request, (_: ModelsInfo.Removed) => changed()),
      child <-- request.state
        .map(RunControls.refused)
        .distinct
        .map(_.fold(emptyNode)(reason => span(Classes.of(Class.Status, Class.StatusFailed), reason)))
    )

  private def allowanceForm(
      of: Option[ModelsInfo.AllowanceStatus],
      allowed: Allowed[Permission.SettingsWrite],
      changed: () => Unit
  ): HtmlElement =
    given Allowed[Permission.SettingsWrite] = allowed
    val request = Request.of(ModelOperations, ModelOperations.SetAllowance, transport)
    val target = Var(of.fold(ModelsInfo.Target(""))(_.target))
    val limits = Var(of.fold("")(ModelsView.limitsText))
    val reserve = Var(of.fold("")(allowance => ModelsView.written(allowance.reservePct)))
    val open = Var(false)
    div(
      Classes.of(Class.AllowanceEdit),
      child <-- open.signal.map(opened =>
        if !opened then
          buttonTag(
            typ := "button",
            Classes.of(Class.Btn, Class.BtnBare, Class.BtnSm),
            if of.isEmpty then "add an allowance" else "change",
            onClick --> (_ => open.set(true))
          )
        else
          formTag(
            Classes.of(Class.Toolbar, Class.AllowanceForm),
            if of.isEmpty then Research.field(target, "claude-code:* or provider:model") else emptyNode,
            input(
              Classes.of(Class.Field, Class.AllowanceLimits),
              aria.label := "limits",
              placeholder := "2M tokens/5h, 20M tokens/7d, 5 usd/day",
              controlled(value <-- limits.signal, onInput.mapToValue --> limits.writer)
            ),
            input(
              Classes.of(Class.Field, Class.AllowanceReserve),
              aria.label := "reserve in percent",
              placeholder := "reserve %",
              controlled(value <-- reserve.signal, onInput.mapToValue --> reserve.writer)
            ),
            buttonTag(typ := "submit", Classes.of(Class.Btn, Class.BtnPrimary, Class.BtnSm), "save"),
            buttonTag(
              typ := "button",
              Classes.of(Class.Btn, Class.BtnSm),
              "cancel",
              onClick --> (_ => open.set(false))
            ),
            onSubmit.preventDefault --> (_ =>
              request.run(
                ModelsInfo.AllowanceSet(
                  target = target.now(),
                  limits = ModelsView.limitsInput(limits.now()),
                  reservePct = RunSelection.entry[ModelsInfo.Reserve](reserve.now().trim.stripSuffix("%").trim)
                )
              )
            )
          )
      ),
      child <-- request.state
        .map(RunControls.refused)
        .distinct
        .map(_.fold(emptyNode)(reason => p(Classes.of(Class.Status, Class.StatusFailed), role := "alert", reason))),
      Research.after(
        request,
        (_: ModelsInfo.AllowanceStatus) =>
          open.set(false)
          changed()
      )
    )

  private def plans(
      info: QuotaInfo,
      writer: Option[Allowed[Permission.SettingsWrite]],
      changed: () => Unit
  ): HtmlElement =
    val now = clock.instant()
    div(
      Classes.of(Class.PlanPools),
      h4("Subscription plans"),
      p(
        Classes.of(Class.Muted),
        "A plan is shared with your own use: a run draws on it only while every window keeps more " +
          "than its floor left, and pauses until the reset otherwise."
      ),
      if info.plans.isEmpty then p(Classes.of(Class.Muted), "No subscription plan reports its limits.")
      else
        ul(
          Classes.of(Class.AllowanceList),
          info.plans.map(pool =>
            li(
              Classes.of(Class.Allowance, ModelsView.poolClass(pool)),
              div(
                Classes.of(Class.AllowanceHead),
                strong(ModelsView.written(pool.title)),
                span(Classes.of(Class.Muted), title := ModelsView.written(pool.floors), ModelsView.floorsLine(pool)),
                span(Classes.of(ModelsView.poolStateClass(pool)), ModelsView.poolState(pool)),
                writer.fold(emptyNode)(write => poolControls(pool, write, changed))
              ),
              div(Classes.of(Class.Muted), ModelsView.refreshLine(pool)),
              if pool.windows.isEmpty then
                div(Classes.of(Class.Muted), "No reading yet: unknown until a run or a fresh reading reads it.")
              else div(pool.windows.map(window => windowRow(window, now)))
            )
          )
        )
      ,
      p(Classes.of(Class.Muted), ModelsView.fallthroughLine(info))
    )

  private def windowRow(window: QuotaInfo.WindowStatus, now: Instant): HtmlElement =
    div(
      Classes.of(Class.AllowanceLimit),
      span(
        Classes.of(Class.AllowanceName),
        title := s"${ModelsView.written(window.limit)} ${ModelsView.written(window.kind)}",
        ModelsView.windowName(window)
      ),
      div(
        Classes.of(Class.AllowanceBar, Class.PlanBar),
        Classes.when(Val(window.usable == QuotaInfo.Usable.Blocked), Class.IsOver),
        role := "img",
        aria.label := s"${ModelsView.written(window.usedPct)} % used, floor at ${ModelsView.written(window.floor)} % left",
        onMountCallback { ctx =>
          ctx.thisNode.ref.writeProperty(s"--${Token.PlanUsed.name}", window.usedPct)
          ctx.thisNode.ref.writeProperty(s"--${Token.PlanFloor.name}", window.floor)
        }
      ),
      span(Classes.of(Class.Muted), ModelsView.windowLine(window, now))
    )

  private def poolControls(
      pool: QuotaInfo.PoolStatus,
      allowed: Allowed[Permission.SettingsWrite],
      changed: () => Unit
  ): HtmlElement =
    given Allowed[Permission.SettingsWrite] = allowed
    val set = Request.of(ModelOperations, ModelOperations.SetPool, transport)
    val refresh = Request.of(ModelOperations, ModelOperations.Refresh, transport)
    val held = pool.held == QuotaInfo.Held.Held
    span(
      " · ",
      buttonTag(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnBare, Class.BtnSm),
        title := (if held then "let agent runs use this plan again" else "pause every agent use of this plan"),
        if held then "release" else "hold",
        onClick --> (_ =>
          set.run(
            (pool.pool, QuotaInfo.PoolSet(hold = Some(if held then QuotaInfo.Held.Free else QuotaInfo.Held.Held), None))
          )
        )
      ),
      " · ",
      buttonTag(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnBare, Class.BtnSm),
        title := "read the plan now",
        disabled <-- refresh.state.map(ModelsView.busy),
        "refresh",
        onClick --> (_ => refresh.run(QuotaInfo.Refresh(Some(pool.pool))))
      ),
      Research.after(set, (_: QuotaInfo.PoolStatus) => changed()),
      Research.after(refresh, (_: Vector[QuotaInfo.Refreshed]) => changed()),
      child <-- set.state
        .map(RunControls.refused)
        .distinct
        .map(_.fold(emptyNode)(reason => span(Classes.of(Class.Status, Class.StatusFailed), reason))),
      child <-- refresh.state
        .map(RunControls.refused)
        .distinct
        .map(_.fold(emptyNode)(reason => span(Classes.of(Class.Status, Class.StatusFailed), reason)))
    )

object ModelsView:
  def written[A](value: A)(using dom: DomValue[A]): String = dom.write(value)

  def providerState(provider: ProvidersInfo.Provider): String = provider.state match
    case ProvidersInfo.State.On  => "on"
    case ProvidersInfo.State.Off => "off"

  def lastOn(info: ProvidersInfo, provider: ProvidersInfo.Provider): Boolean =
    provider.state == ProvidersInfo.State.On &&
      info.providers.count(_.state == ProvidersInfo.State.On) == 1

  def switched(provider: ProvidersInfo.Provider): (ProvidersInfo.Name, ProvidersInfo.Switch) =
    provider.provider -> ProvidersInfo.Switch(
      if provider.state == ProvidersInfo.State.On then ProvidersInfo.On(literal = false)
      else ProvidersInfo.On(literal = true)
    )

  def toggle(
      info: ProvidersInfo,
      provider: ProvidersInfo.Provider,
      request: Request[(ProvidersInfo.Name, ProvidersInfo.Switch), ProvidersInfo]
  ): HtmlElement =
    val name = written(provider.provider)
    if lastOn(info, provider) then
      Confirmation(
        action = s"Switch $name off",
        question = "This is the last provider that is on: with it off no agent runs. Switch it off?",
        act = () => request.run(switched(provider))
      ).element
    else
      buttonTag(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnSm),
        if provider.state == ProvidersInfo.State.On then s"Switch $name off" else s"Switch $name on",
        onClick --> (_ => request.run(switched(provider)))
      )

  def roleStanding(role: ProvidersInfo.Role): String = role.standing match
    case ProvidersInfo.Standing.Runs     => role.model.fold("a model")(written(_))
    case ProvidersInfo.Standing.Waits    => "waits: every model's allowance is spent for now"
    case ProvidersInfo.Standing.Unusable => "no usable model"

  def notReadyLine(found: ProvidersInfo.NotReady): String = s"${written(found.model)}: ${written(found.detail)}"

  def refused: HtmlElement =
    p(Classes.of(Class.Status, Class.StatusFailed), "Reading the AI models is not permitted.")

  def busy[O](state: Loaded[O]): Boolean = state match
    case Loaded.Loading(_)                                                                         => true
    case Loaded.Idle | Loaded.Ready(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => false

  def source(found: ModelsInfo.Source): String = found match
    case ModelsInfo.Source.Config => "Config"
    case ModelsInfo.Source.Saved  => "Saved"

  def humanize(id: String): String =
    val words = id.trim.replace(':', '\u0000').replaceAll("[_-]+", " ").replace("\u0000", ": ").replaceAll("\\s+", " ")
    words.headOption.fold(words)(first => s"${first.toUpper}${words.drop(1)}")

  def roleName(role: ModelsInfo.Role): String = humanize(written(role))

  def entryClass(found: ModelsInfo.Standing): Class = found match
    case ModelsInfo.Standing.Usable                                    => Class.IsUsable
    case ModelsInfo.Standing.Unready | ModelsInfo.Standing.Unavailable => Class.IsUnready
    case ModelsInfo.Standing.Exhausted                                 => Class.IsPaused

  def entryTitle(entry: ModelsInfo.ChainEntry): String =
    val why = entry.why.map(written(_))
    if why.isEmpty then
      entry.standing match
        case ModelsInfo.Standing.Usable      => "usable"
        case ModelsInfo.Standing.Unready     => "not ready"
        case ModelsInfo.Standing.Unavailable => "unavailable"
        case ModelsInfo.Standing.Exhausted   => "spent"
    else why.mkString(" · ")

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

  def limitsText(allowance: ModelsInfo.AllowanceStatus): String = allowance.limits.map(written(_)).mkString(", ")

  def allowanceLine(allowance: ModelsInfo.AllowanceStatus): String =
    val reserve = written(allowance.reservePct)
    s" · ${source(allowance.source)}" + (if reserve == "0" then "" else s" · reserve $reserve%")

  def allowanceClass(allowance: ModelsInfo.AllowanceStatus): Option[Class] = allowance.usable.map {
    case ModelsInfo.Usability.Usable   => Class.IsUsable
    case ModelsInfo.Usability.Unusable => Class.IsPaused
  }

  def belowReserve(allowance: ModelsInfo.AllowanceStatus): String =
    " · below its reserve" + allowance.freesAt.fold(" (does not free by itself)")(at => s" until ${written(at)}")

  def usedPct(use: ModelsInfo.LimitUse): Int =
    val used = amount(use.used)
    val total = used + amount(use.remaining).max(BigDecimal(0))
    if total <= 0 then 100
    else (used / total * 100).setScale(0, BigDecimal.RoundingMode.HALF_UP).toInt.max(0).min(100)

  def useLine(use: ModelsInfo.LimitUse): String =
    val reserve = amount(use.reserve)
    s"${measured(use.used, use.limit)} used · ${measured(use.remaining, use.limit)} left" +
      (if reserve > 0 then s" · reserve ${measured(use.reserve, use.limit)}" else "") +
      use.freesAt.fold("")(at => s" · frees ${written(at)}")

  def measured(figure: ModelsInfo.Amount, limit: ModelsInfo.Limit): String =
    val value = amount(figure)
    if written(limit).toLowerCase(Locale.ROOT).contains("usd") then s"${usd(value)} USD" else compact(value)

  private def amount(figure: ModelsInfo.Amount): BigDecimal = BigDecimal(written(figure))

  private def usd(value: BigDecimal): String =
    value
      .setScale(if value != 0 && value.abs < BigDecimal("0.0001") then 6 else 4, BigDecimal.RoundingMode.HALF_UP)
      .toString

  private def compact(value: BigDecimal): String =
    val rounded = value.setScale(0, BigDecimal.RoundingMode.HALF_UP)
    val thousand = BigDecimal(1000)
    Vector(thousand.pow(3) -> "G", thousand.pow(2) -> "M", thousand -> "k")
      .collectFirst {
        case (unit, suffix) if rounded >= unit && (rounded / unit).isWhole =>
          (rounded / unit).bigDecimal.toBigInteger.toString + suffix
      }
      .fold(rounded.bigDecimal.stripTrailingZeros.toPlainString)(identity)

  def limitWindow(limit: ModelsInfo.Limit): String =
    written(limit).split('/').toList match
      case _ :: window :: Nil => windowWord(window.trim)
      case _                  => written(limit)

  def windowWord(kind: String): String =
    def span(window: Duration): String =
      if window.compareTo(Duration.ofDays(7)) == 0 then "This week's limit"
      else if window.compareTo(Duration.ofDays(1)) == 0 then "Today's limit"
      else if window.toHoursPart == 0 && window.toMinutesPart == 0 then s"${window.toDays}-day limit"
      else if window.toMinutesPart == 0 then s"${window.toHours}-hour limit"
      else s"${window.toMinutes}-minute limit"
    val last = kind.trim.toLowerCase(Locale.ROOT).split('/').toList.lastOption.fold("")(part => s"$part")
    def counted(suffix: Char, unit: Duration): Option[String] =
      Option
        .when(last.lastOption.contains(suffix))(last.dropRight(1))
        .filter(digits => digits.nonEmpty && digits.forall(_.isDigit))
        .flatMap(_.toLongOption)
        .map(count => span(unit.multipliedBy(count)))
    counted('m', Duration.ofMinutes(1))
      .orElse(counted('h', Duration.ofHours(1)))
      .orElse(counted('d', Duration.ofDays(1)))
      .getOrElse(named(last))

  private def named(last: String): String =
    last match
      case "five_hour"                     => "5-hour limit"
      case "seven_day"                     => "This week's limit"
      case "one_day" | "daily" | "day"     => "Today's limit"
      case "week"                          => "This week's limit"
      case s if s.startsWith("seven_day_") => s"This week's limit (${humanize(s.stripPrefix("seven_day_"))})"
      case s if s.startsWith("five_hour_") => s"5-hour limit (${humanize(s.stripPrefix("five_hour_"))})"
      case other                           => humanize(other)

  def windowName(window: QuotaInfo.WindowStatus): String =
    val limit = written(window.limit)
    val kind = windowWord(written(window.kind))
    if limit == "claude" || limit == "codex" then kind else s"${humanize(limit)}: ${kind.toLowerCase(Locale.ROOT)}"

  def floorsText(floors: QuotaInfo.Floors): String =
    written(floors)
      .split(",")
      .toList
      .map(_.trim)
      .filter(_.nonEmpty)
      .map(floor =>
        floor.split("=", 2) match
          case Array(kind, percent) =>
            s"${windowWord(kind.trim).toLowerCase(Locale.ROOT)} ${percent.trim.stripSuffix("%")} %"
          case _ => floor
      )
      .mkString(", ")

  def floorsLine(pool: QuotaInfo.PoolStatus): String =
    val floors = floorsText(pool.floors)
    s" · floors ${if floors.isEmpty then "none" else floors} (${source(pool.floorsSource).toLowerCase(Locale.ROOT)})"

  def poolClass(pool: QuotaInfo.PoolStatus): Class =
    if pool.usable == QuotaInfo.Usable.Usable && pool.held == QuotaInfo.Held.Free then Class.IsUsable
    else Class.IsPaused

  def poolStateClass(pool: QuotaInfo.PoolStatus): Class =
    if pool.usable == QuotaInfo.Usable.Usable && pool.held == QuotaInfo.Held.Free then Class.Muted
    else Class.RunPaused

  def poolState(pool: QuotaInfo.PoolStatus): String =
    val reasons = pool.reasons.map(written(_)).mkString("; ")
    if pool.held == QuotaInfo.Held.Held then " · held"
    else
      pool.usable match
        case QuotaInfo.Usable.Usable =>
          if reasons.isEmpty then " · usable" else s" · usable ($reasons)"
        case QuotaInfo.Usable.Blocked =>
          val why = if reasons.isEmpty then "below its floor" else reasons
          s" · paused: $why" + pool.until.fold("")(at => s" until ${written(at)}")

  def refreshLine(pool: QuotaInfo.PoolStatus): String =
    val count = written(pool.refreshesToday)
    val login = pool.login match
      case QuotaInfo.Login.Present => ""
      case QuotaInfo.Login.Missing => " · no login"
      case QuotaInfo.Login.Unknown => ""
    s"Refreshed $count time${if count == "1" then "" else "s"} today" +
      pool.lastRefresh.fold("")(last => s" · last ${written(last)}") + login

  def windowLine(window: QuotaInfo.WindowStatus, now: Instant): String =
    val stale = window.staleness match
      case QuotaInfo.Staleness.Fresh => ""
      case QuotaInfo.Staleness.Stale => " (stale)"
    val read = summon[DomText[Instant]]
      .read(written(window.observedAt))
      .fold(_ => written(window.observedAt), past => Ago.between(past = past, now = now).phrase)
    s"${written(window.usedPct)} % used · floor ${written(window.floor)} % left" +
      window.resetsAt.fold("")(at => s" · resets ${written(at)}") +
      s" · read $read from ${written(window.source)}$stale" +
      window.why.fold("")(why => s" · ${written(why)}")

  def fallthroughLine(info: QuotaInfo): String =
    val falling = info.fallthrough.filter(_.fallthrough == ModelsInfo.Fallthrough.Allowed)
    if falling.isEmpty then "No chain falls from a plan below its floor to a paid key."
    else s"May fall from a plan to a paid key: ${falling.map(role => roleName(role.role)).mkString(", ")}."

  def doctorBlock(doctor: DoctorInfo): HtmlElement =
    def level(found: DoctorInfo.Level): HtmlElement = found match
      case DoctorInfo.Level.Ok   => span(Classes.of(Class.DoctorLevel, Class.LevelOk), "ok")
      case DoctorInfo.Level.Warn => span(Classes.of(Class.DoctorLevel, Class.LevelWarn), "warn")
      case DoctorInfo.Level.Fail => span(Classes.of(Class.DoctorLevel, Class.LevelFail), "fail")
    def checks(found: Vector[DoctorInfo.Check]): HtmlElement =
      ul(
        Classes.of(Class.DoctorChecks),
        found.map(check => li(level(check.level), s" ${written(check.name)}: ${written(check.detail)}"))
      )
    def worst(provider: DoctorInfo.Provider): DoctorInfo.Level =
      if provider.checks.exists(_.level == DoctorInfo.Level.Fail) then DoctorInfo.Level.Fail
      else if provider.checks.exists(_.level == DoctorInfo.Level.Warn) then DoctorInfo.Level.Warn
      else DoctorInfo.Level.Ok
    div(
      Classes.of(Class.Doctor),
      h4(doctor.reach match
        case DoctorInfo.Reach.Online  => "Provider check"
        case DoctorInfo.Reach.Offline => "Provider check (offline)"),
      checks(doctor.checks),
      doctor.providers.map(provider =>
        detailsTag(
          summaryTag(
            level(worst(provider)),
            s" ${written(provider.provider)}",
            span(
              Classes.of(Class.Muted),
              provider.used match
                case DoctorInfo.Used.Used   => s" · used by ${provider.models.map(written(_)).mkString(", ")}"
                case DoctorInfo.Used.Unused => " · no role uses it"
            )
          ),
          checks(provider.checks)
        )
      )
    )
