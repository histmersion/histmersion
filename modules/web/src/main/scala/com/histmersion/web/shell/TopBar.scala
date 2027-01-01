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
        span(Classes.of(Class.BrandName), "Histmersion")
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
        child <-- entitlements
          .distinctBy(held =>
            (held.allowed[Permission.SettingsRead].isDefined, held.allowed[Permission.SettingsWrite].isDefined)
          )
          .map(themed),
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

  private def themed(held: Entitlements): HtmlElement =
    val read = held.allowed[Permission.SettingsRead].map { reading =>
      given Allowed[Permission.SettingsRead] = reading
      Request.of(SettingsOperations, SettingsOperations.Read, transport)
    }
    span(
      Classes.of(Class.BtnGroup),
      read.fold(emptyMod)(request =>
        Seq(
          request.state --> {
            case Loaded.Ready(page) => theme.set(Theme.chosen(page))
            case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
          },
          onMountCallback(_ => request.run(Some(Theme.key)))
        )
      ),
      held.allowed[Permission.SettingsWrite] match
        case Some(writing) => themeButton(read)(using writing)
        case None          => themeToggle
    )

  private def themeToggle: HtmlElement =
    button(
      typ := "button",
      Classes.of(Class.Btn, Class.BtnGhost, Class.BtnIcon, Class.ThemeBtn),
      Classes.when(theme.signal.map(_ == Theme.System), Class.IsSystem),
      aria.label <-- theme.signal.map(_.tooltip),
      title <-- theme.signal.map(_.tooltip),
      child <-- theme.signal.map(_.icon.element),
      onClick --> (_ => theme.update(_.next))
    )

  private def themeButton(read: Option[Request[Option[Field.Key], SettingsPage]])(using
      Allowed[Permission.SettingsWrite]
  ): HtmlElement =
    val save = Request.of(SettingsOperations, SettingsOperations.Save, transport)
    themeToggle.amend(
      onClick --> (_ => save.run(Theme.write(theme.now()))),
      save.state.changes.collect { case Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => () } -->
        (_ => read.foreach(_.run(Some(Theme.key))))
    )
