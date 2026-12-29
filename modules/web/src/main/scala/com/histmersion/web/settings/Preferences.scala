package com.histmersion
package web.settings

import api.kernel.style.Class
import api.settings.instance.{InstanceOperations, UiConfig}
import web.kernel.entitlement.Entitlements
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Request}
import web.kernel.route.HashState
import web.setup.Wizard
import web.shell.{ResearchSection, Route, SettingsSection, Theme}
import web.windows.{UiState, WindowKey}

import com.raquo.laminar.api.L.*

final class Preferences(
    transport: Fetcher,
    open: WindowKey => Unit,
    go: Route => Unit,
    theme: Var[Theme],
    hash: HashState[UiState],
    baseCredits: Signal[Vector[String]]
):
  private val settings: Settings = Settings(transport, theme, hash)
  private val installation: Installation^{open} = Installation(transport, open, baseCredits)
  private val downloads: Downloads = Downloads(transport)
  private val data: DataPage = DataPage(transport)
  private val wizard: Wizard^{go} = Wizard(transport, downloads, go, hash.current.map(_.map.camera))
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
      dataAttr("section") := section.slug,
      Preferences.heading(section),
      section match
        case SettingsSection.General | SettingsSection.Finders | SettingsSection.Advanced =>
          div(Classes.of(Class.SettingsSection), lead(section), settings.element(section, held))
        case SettingsSection.Agents | SettingsSection.Calibre | SettingsSection.Backups | SettingsSection.Plugins =>
          div(
            Classes.of(Class.SettingsSection),
            lead(section),
            settings.element(section, held),
            installation.element(section, held, configured)
          )
        case SettingsSection.Keys =>
          div(
            Classes.of(Class.SettingsSection),
            installation.element(section, held, configured),
            settings.element(section, held)
          )
        case SettingsSection.Data                            => data.element(held, configured)
        case SettingsSection.People                          => people
        case SettingsSection.Credits | SettingsSection.About =>
          installation.element(section, held, configured)
    )

  private def link(route: Route, words: String): HtmlElement = a(Route.followed(route, go), words)

  private def lead(section: SettingsSection): Node = section match
    case SettingsSection.Agents =>
      p(
        Classes.of(Class.SettingsLead),
        "Research agents are optional: Histmersion works without them. Which model does which task is chosen in ",
        link(Route.Research(ResearchSection.Models), "Research › AI models and limits"),
        "; the providers' keys are in ",
        link(Route.Settings(SettingsSection.Keys), "Keys and passwords"),
        "."
      )
    case SettingsSection.Advanced =>
      p(
        Classes.of(Class.SettingsLead),
        "Every setting there is, with its default. A setting a credential holds is in Keys and passwords. Changing " +
          "these is rarely needed; the settings file can also be edited by hand."
      )
    case SettingsSection.General | SettingsSection.Data | SettingsSection.Finders | SettingsSection.Keys |
        SettingsSection.Calibre | SettingsSection.Backups | SettingsSection.Plugins | SettingsSection.People |
        SettingsSection.Credits | SettingsSection.About =>
      emptyNode

  private def people: HtmlElement =
    sectionTag(
      Classes.of(Class.SettingsCard),
      Settings.head("One person, one key", None),
      div(
        Classes.of(Class.SettingsCardBody),
        p(
          "Histmersion has no accounts yet: whoever can open this page can read everything. When the server is set to " +
            "ask for a key, every change needs it — see ",
          link(Route.Settings(SettingsSection.Keys), "Keys and passwords"),
          "."
        ),
        p(
          Classes.of(Class.Muted),
          "People with their own sign-in and roles will be managed here once Histmersion can share a collection."
        )
      )
    )

object Preferences:
  def heading(section: SettingsSection): HtmlElement =
    div(
      h1(Classes.of(Class.PageTitle), section.label),
      section.lead.map(text => p(Classes.of(Class.SettingsPageLead), text))
    )
