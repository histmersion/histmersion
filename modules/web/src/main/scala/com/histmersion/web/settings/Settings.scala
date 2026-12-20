package com.histmersion
package web.settings

import api.kernel.operation.Permission
import api.kernel.style.Class
import api.settings.{Field, Page, SettingsOperations, Written}
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.shell.SettingsSection

import com.raquo.laminar.api.L.*

final class Settings(transport: Fetcher):
  private val page: Var[Option[Page]] = Var(None)
  private val draft: Var[Draft] = Var(Draft(Vector.empty, Map.empty))
  private val saved: Var[Option[Written]] = Var(None)
  private val reloaded: Var[Option[Written.ReloadReport]] = Var(None)

  def element(section: SettingsSection, held: Entitlements): HtmlElement =
    held.allowed[Permission.SettingsRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.SettingsRead] = allowed
      val read = Request.of(SettingsOperations, SettingsOperations.Read, transport)
      val busy = Var(false)
      val query = Var(Draft.Text(""))
      div(
        Classes.of(Class.SettingsPage),
        read.state --> {
          case Loaded.Ready(answer) =>
            page.set(Some(answer))
            draft.set(Draft.of(answer))
          case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
        },
        p(
          Classes.bound(read.state.map(Sidebar.statusClasses)),
          child.text <-- read.state.map(Sidebar.line[Page](_ => ""))
        ),
        child <-- saved.signal.map(_.fold[HtmlElement](span())(Settings.notice)),
        child.text <-- reloaded.signal.map(_.fold("")(Settings.reloaded)),
        Option.when(section == SettingsSection.Advanced)(
          input(
            typ := "search",
            Classes.of(Class.Field),
            aria.label := "Find a setting",
            placeholder := "Find a setting",
            controlled(
              value <-- query.signal.map(Sidebar.written(_)),
              onInput.mapToValue --> (text => query.set(Draft.Text.entered(text)))
            )
          )
        ),
        button(
          typ := "button",
          Classes.of(Class.Btn),
          "Refresh settings",
          disabled <-- draft.signal
            .combineWith(busy.signal, read.state)
            .map((current, writing, loading) => current.edits.nonEmpty || writing || Sidebar.busy(loading)),
          onClick --> (_ => read.run(None))
        ),
        child <-- page.signal.map {
          case None            => emptyNode
          case Some(described) =>
            div(
              described.problems
                .map(problem => p(Classes.of(Class.Status, Class.StatusFailed), Sidebar.written(problem))),
              (if section == SettingsSection.Advanced then
                 described.sections
                   .map(group => Page.Section(group.id, group.doc, group.fields.filter(_.credential.isEmpty)))
               else Sections.in(described, section)).map(group => form(group, busy.signal, held, query.signal)),
              held.allowed[Permission.SettingsWrite].fold(emptyNode) { writable =>
                given Allowed[Permission.SettingsWrite] = writable
                saving(described, read, busy)
              }
            )
        },
        onMountCallback(_ => if page.now().isEmpty then read.run(None))
      )
    }

  private def form(
      group: Page.Section,
      busy: Signal[Boolean],
      held: Entitlements,
      query: Signal[Draft.Text]
  ): HtmlElement =
    val access = if held.allowed[Permission.SettingsWrite].isDefined then SettingControl.Access.Write
    else SettingControl.Access.Read
    sectionTag(
      Classes.of(Class.SettingsCard),
      Classes.when(query.map(text => !group.fields.exists(text.matches)), Class.IsHidden),
      h2(Classes.of(Class.PanelTitle), Sidebar.written(group.id)),
      p(Classes.of(Class.SettingDoc), Sidebar.written(group.doc)),
      group.fields.map(field =>
        SettingControl
          .element(field, draft, busy, access)
          .amend(
            Classes.when(query.map(text => !text.matches(field)), Class.IsHidden)
          )
      )
    )

  private def saving(
      described: Page,
      read: Request[Option[Field.Key], Page],
      busy: Var[Boolean]
  )(using Allowed[Permission.SettingsWrite]): HtmlElement =
    val save = Request.of(SettingsOperations, SettingsOperations.Save, transport)
    val reload = Request.of(SettingsOperations, SettingsOperations.Reload, transport)
    val restart = Request.of(SettingsOperations, SettingsOperations.RestartServer, transport)
    div(
      Classes.of(Class.SettingsSave),
      save.state.combineWith(reload.state, restart.state, read.state).map { (writing, reloading, restarting, reading) =>
        Sidebar.busy(writing) || Sidebar.busy(reloading) || Sidebar.busy(restarting) || Sidebar.busy(reading)
      } --> busy.writer,
      save.state --> {
        case Loaded.Ready(answer) =>
          saved.set(Some(answer))
          read.run(None)
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      div(
        Classes.of(Class.Toolbar),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnPrimary),
          "Save",
          disabled <-- draft.signal
            .combineWith(busy.signal)
            .map((current, writing) => current.edits.isEmpty || writing),
          onClick --> (_ => save.run(draft.now().write(described.version)))
        ),
        button(
          typ := "button",
          Classes.of(Class.Btn),
          "Undo",
          disabled <-- draft.signal
            .combineWith(busy.signal)
            .map((current, writing) => current.edits.isEmpty || writing),
          onClick --> (_ => draft.update(_.undone))
        ),
        button(
          typ := "button",
          Classes.of(Class.Btn),
          "Reload settings",
          disabled <-- draft.signal
            .combineWith(busy.signal)
            .map((current, writing) => current.edits.nonEmpty || writing),
          onClick --> (_ => reload.run(()))
        )
      ),
      p(
        Classes.bound(save.state.map(Sidebar.statusClasses)),
        child.text <-- save.state.map(Sidebar.line[Written](_ => "Saved."))
      ),
      p(
        Classes.bound(reload.state.map(Sidebar.statusClasses)),
        child.text <-- reload.state.map(Sidebar.line[Written.ReloadReport](Settings.reloaded))
      ),
      reload.state --> {
        case Loaded.Ready(answer) =>
          reloaded.set(Some(answer))
          read.run(None)
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      Option.when(described.restartable == Page.Restartable(literal = true))(
        button(
          typ := "button",
          Classes.of(Class.Btn),
          "Restart server",
          disabled <-- busy.signal,
          onClick --> (_ => restart.run(()))
        )
      ),
      p(
        Classes.bound(restart.state.map(Sidebar.statusClasses)),
        child.text <-- restart.state.map(Sidebar.line(answer => Sidebar.written(answer.notice)))
      )
    )

object Settings:
  def notice(written: Written): HtmlElement =
    div(
      role := "status",
      p(Classes.of(Class.Status), "Saved."),
      written.restart.map(note =>
        p(Classes.of(Class.Status), s"Restart needed for ${Sidebar.written(note.key)}: ${Sidebar.written(note.why)}")
      ),
      written.warnings.map(warning => p(Classes.of(Class.Status), Sidebar.written(warning))),
      written.reload.map(report => p(Classes.of(Class.Status), reloaded(report)))
    )

  def reloaded(report: Written.ReloadReport): String =
    if report.errors.nonEmpty then report.errors.map(Sidebar.written(_)).mkString("; ")
    else
      val restart = if report.restartOnly.isEmpty then ""
      else s" Restart needed for ${report.restartOnly.map(Sidebar.written(_)).mkString(", ")}."
      val warnings = report.warnings.map(Sidebar.written(_)).mkString("; ")
      s"Settings reloaded.$restart $warnings"
