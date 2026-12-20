package com.histmersion
package web.settings

import api.kernel.style.Class
import api.settings.instance.{InstanceOperations, UiConfig}
import web.kernel.entitlement.Entitlements
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Request}
import web.setup.Wizard
import web.shell.{Route, SettingsSection}
import web.windows.WindowKey

import com.raquo.laminar.api.L.*

final class Preferences(transport: Fetcher, open: WindowKey => Unit, go: Route => Unit):
  private val settings: Settings = Settings(transport)
  private val installation: Installation^{open} = Installation(transport, open)
  private val downloads: Downloads = Downloads(transport)
  private val reference: ReferenceData = ReferenceData(transport)
  private val wizard: Wizard^{go} = Wizard(transport, downloads, go)
  private val config: Request[Unit, UiConfig] =
    Request.bootstrap(InstanceOperations, InstanceOperations.Config, transport)

  def element(section: SettingsSection, held: Entitlements): HtmlElement =
    configured(Some(section), held)

  def setup(held: Entitlements): HtmlElement = configured(None, held)

  def about(held: Entitlements): HtmlElement = installation.about(held)

  private def configured(section: Option[SettingsSection], held: Entitlements): HtmlElement =
    div(
      Panels.status(config.state)(_ => ""),
      child <-- config.state.map(_.shown).distinct.map {
        case None             => span()
        case Some(configured) =>
          section match
            case Some(current) => content(current, held, configured)
            case None          => wizard.element(held, configured)
      },
      onMountCallback(_ => config.run(()))
    )

  private def content(section: SettingsSection, held: Entitlements, configured: UiConfig): HtmlElement =
    div(
      Classes.of(Class.SettingsPage),
      if section == SettingsSection.About || section == SettingsSection.Credits then emptyNode
      else settings.element(section, held),
      installation.element(section, held, configured),
      if section == SettingsSection.Data then
        div(
          reference.maps(held, _.launch(held, transport, downloads, Download.Launch.Manual), ReferenceData.Mode.Manage),
          reference.background(held, _.launch(held, transport, downloads, Download.Launch.Manual)),
          installation.storage(held),
          downloads.element(held, configured)
        )
      else emptyNode,
      if section == SettingsSection.General then
        button(typ := "button", Classes.of(Class.Btn), "Run setup", onClick --> (_ => go(Route.Setup)))
      else emptyNode
    )
