package com.histmersion
package web.shell

import api.kernel.operation.Permission
import api.kernel.style.Class
import api.settings.{Field, Page as SettingsPage, SettingsOperations}
import api.settings.instance.UiConfig
import web.explore.Explore
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*

final class TopBar(
    transport: Fetcher,
    current: Signal[Route],
    go: Route => Unit,
    entitlements: Signal[Entitlements],
    config: Signal[Loaded[UiConfig]]
):
  val theme: Var[Theme] = Var(Theme.served())

  def element(search: UiConfig => HtmlElement, status: Signal[Node]): HtmlElement =
    headerTag(
      Classes.of(Class.ShellBar),
      a(
        Classes.of(Class.ShellBrand),
        aria.label := "Histmersion — explore",
        Route.followed(Route.Explore, go),
        span(Classes.of(Class.BrandMark), aria.hidden := true, "H"),
        span("Histmersion")
      ),
      navTag(
        Classes.of(Class.Places),
        aria.label := "Main",
        Route.Tab.values.toVector.map(tab => tabLink(tab))
      ),
      child <-- config.map(Explore.ready).distinct.map(_.fold(emptyNode)(search)),
      div(
        Classes.of(Class.TopStatus),
        child <-- status,
        child <-- entitlements.map(_.allowed[Permission.SettingsRead]).distinctBy(_.isDefined).map {
          case Some(reading) => themed(using reading)
          case None          => emptyNode
        },
        child <-- config.map(_.shown.flatMap(Shell.help)).distinct.map(_.fold(emptyNode)(helpLink))
      )
    )

  private def tabLink(tab: Route.Tab): HtmlElement =
    a(
      Classes.of(Class.PlaceTab),
      Classes.when(current.map(_.tab.contains(tab)), Class.IsCurrent),
      aria.current <-- current.map(route => if route.tab.contains(tab) then "page" else "false"),
      Route.followed(tab.entry, go),
      tab.label
    )

  private def helpLink(address: String): HtmlElement =
    a(
      Classes.of(Class.Btn, Class.BtnGhost, Class.HelpLink),
      href := address,
      target := "_blank",
      rel := "noopener",
      "Help"
    )

  private def themed(using Allowed[Permission.SettingsRead]): HtmlElement =
    val read = Request.of(SettingsOperations, SettingsOperations.Read, transport)
    span(
      Classes.of(Class.BtnGroup),
      read.state --> {
        case Loaded.Ready(page) => theme.set(Theme.chosen(page))
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      child <-- entitlements.map(_.allowed[Permission.SettingsWrite]).distinctBy(_.isDefined).map {
        case Some(writing) => themeButton(read)(using writing)
        case None          => emptyNode
      },
      onMountCallback(_ => read.run(Some(Theme.key)))
    )

  private def themeButton(read: Request[Option[Field.Key], SettingsPage])(using
      Allowed[Permission.SettingsWrite]
  ): HtmlElement =
    val save = Request.of(SettingsOperations, SettingsOperations.Save, transport)
    button(
      typ := "button",
      Classes.of(Class.Btn, Class.BtnGhost, Class.BtnIcon, Class.ThemeBtn),
      Classes.when(theme.signal.map(_ == Theme.System), Class.IsSystem),
      aria.label <-- theme.signal.map(_.tooltip),
      title <-- theme.signal.map(_.tooltip),
      child <-- theme.signal.map(_.icon.element),
      onClick --> { _ =>
        val chosen = theme.now().next
        theme.set(chosen)
        save.run(Theme.write(chosen))
      },
      save.state.changes.collect { case Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => () } -->
        (_ => read.run(Some(Theme.key)))
    )
