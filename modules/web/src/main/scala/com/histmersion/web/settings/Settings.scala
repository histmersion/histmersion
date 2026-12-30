package com.histmersion
package web.settings

import api.kernel.operation.Permission
import api.kernel.style.Class
import api.plugins.{PluginsOperations, PluginsReport}
import api.settings.{Field, Page, SettingsOperations, Write, Written}
import kernel.boundary.dom.DomValue
import web.explore.MapMotion
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.HashState
import web.shell.{SettingsSection, Theme}
import web.windows.UiState

import com.raquo.laminar.api.L.*
import hearth.kindlings.optics.syntax.*

final class Settings(transport: Fetcher, theme: Var[Theme], hash: HashState[UiState]):
  private val page: Var[Option[Page]] = Var(None)
  private val plugins: Var[Option[PluginsReport]] = Var(None)

  def element(section: SettingsSection, held: Entitlements): HtmlElement =
    held.allowed[Permission.SettingsRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.SettingsRead] = allowed
      val read = Request.of(SettingsOperations, SettingsOperations.Read, transport)
      val listed = Request.of(PluginsOperations, PluginsOperations.List, transport)
      val access =
        if held.allowed[Permission.SettingsWrite].isDefined then SettingControl.Access.Write
        else SettingControl.Access.Read
      div(
        Classes.of(Class.SettingsSection),
        read.state --> {
          case Loaded.Ready(answer) => page.set(Some(answer))
          case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
        },
        listed.state --> {
          case Loaded.Ready(answer) => plugins.set(Some(answer))
          case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
        },
        p(
          Classes.bound(read.state.map(Sidebar.statusClasses)),
          child.text <-- read.state.map(Sidebar.line[Page](_ => ""))
        ),
        section match
          case SettingsSection.General  => general(held, read)
          case SettingsSection.Keys     => keys(held, read)
          case SettingsSection.Advanced => advanced(held, read, access)
          case SettingsSection.Finders | SettingsSection.Agents | SettingsSection.Calibre | SettingsSection.Backups =>
            div(
              Classes.of(Class.SettingsSection),
              children <-- plugins.signal
                .map(report => Settings.cards(section, report).map(card => form(card, held, read, access)))
            )
          case SettingsSection.Plugins =>
            div(
              Classes.of(Class.SettingsSection),
              children <-- plugins.signal
                .combineWith(page.signal.map(Settings.pluginCards).distinct)
                .map((report, declared) =>
                  (Settings.cards(section, report) ++ declared).map(card => form(card, held, read, access))
                )
            )
          case SettingsSection.Data | SettingsSection.People | SettingsSection.Credits | SettingsSection.About =>
            emptyNode
        ,
        onMountCallback { _ =>
          read.run(None)
          if section == SettingsSection.Finders || section == SettingsSection.Plugins then listed.run(())
        }
      )
    }

  private def form(
      card: Settings.Card,
      held: Entitlements,
      read: Request[Option[Field.Key], Page],
      access: SettingControl.Access
  ): HtmlElement =
    val draft = Var(Draft(Vector.empty, Map.empty))
    val busy = Var(false)
    sectionTag(
      Classes.of(Class.SettingsCard),
      page.signal --> (_.foreach(found => draft.update(_.refreshed(Settings.fields(found, card))))),
      Settings.head(card.title, card.intro),
      div(
        Classes.of(Class.SettingsCardBody),
        children <-- page.signal.map {
          case None        => Vector(p(Classes.of(Class.Muted), "Loading…"))
          case Some(found) =>
            card.items.flatMap(item =>
              Settings
                .field(found, item)
                .map(field => SettingControl.element(field, draft, busy.signal, access, item.name, item.help))
            )
        }
      ),
      saveBar(draft, busy, held, read, () => Write.LiteralConsent(literal = false))
    )

  private def saveBar(
      draft: Var[Draft],
      busy: Var[Boolean],
      held: Entitlements,
      read: Request[Option[Field.Key], Page],
      consent: () => Write.LiteralConsent
  ): HtmlElement =
    div(
      Classes.of(Class.SettingsSave),
      held
        .allowed[Permission.SettingsWrite]
        .fold[HtmlElement](
          div(Classes.of(Class.PaneNote), "A key that may change settings is needed to change these.")
        ) { writable =>
          given Allowed[Permission.SettingsWrite] = writable
          val save = Request.of(SettingsOperations, SettingsOperations.Save, transport)
          val result = Var(Option.empty[Loaded[Written]])
          div(
            save.state --> { loaded =>
              busy.set(Sidebar.busy(loaded))
              loaded match
                case Loaded.Ready(_) =>
                  result.set(Some(loaded))
                  draft.update(_.undone)
                  read.run(None)
                case Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => result.set(Some(loaded))
                case Loaded.Idle | Loaded.Loading(_)                           => ()
            },
            div(
              Classes.of(Class.Toolbar),
              button(
                typ := "button",
                Classes.of(Class.Btn, Class.BtnPrimary),
                child.text <-- draft.signal.map(current => Settings.saveLabel(current.edits.size)),
                disabled <-- draft.signal
                  .combineWith(busy.signal)
                  .map((current, writing) => current.edits.isEmpty || writing),
                onClick --> (_ =>
                  page.now().foreach(found => save.run(Settings.written(draft.now(), found.version, consent())))
                )
              ),
              button(
                typ := "button",
                Classes.of(Class.Btn, Class.BtnGhost),
                "Undo",
                disabled <-- draft.signal.map(_.edits.isEmpty),
                onClick --> (_ => draft.update(_.undone))
              )
            ),
            child <-- result.signal.map(_.fold[HtmlElement](span())(loaded => notice(loaded, result)))
          )
        }
    )

  private def notice(loaded: Loaded[Written], result: Var[Option[Loaded[Written]]])(using
      Allowed[Permission.SettingsWrite]
  ): HtmlElement =
    div(
      Classes.of(Class.SettingsNotice),
      role := "status",
      loaded match
        case Loaded.Ready(written) => saved(written)
        case other @ (Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_)) =>
          p(Classes.of(Class.Status, Class.StatusFailed), Sidebar.line[Written](_ => "")(other))
      ,
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnGhost, Class.BtnSm),
        "Dismiss",
        onClick --> (_ => result.set(None))
      )
    )

  private def saved(written: Written)(using Allowed[Permission.SettingsWrite]): HtmlElement =
    val reloadErrors = written.reload.toVector.flatMap(_.errors)
    div(
      Classes.of(Class.SettingsSaved),
      p(Classes.of(Class.SettingsSavedLine), Settings.savedLine(written)),
      Option.when(written.restart.nonEmpty)(restartLine(written)),
      written.warnings.map(warning => p(Classes.of(Class.SettingWarning), Settings.text(warning))),
      reloadErrors.map(error =>
        p(
          Classes.of(Class.Status, Class.StatusFailed),
          s"The server did not take the change on: ${Settings.text(error)}"
        )
      )
    )

  private def restartLine(written: Written)(using Allowed[Permission.SettingsWrite]): HtmlElement =
    val restart = Request.of(SettingsOperations, SettingsOperations.RestartServer, transport)
    div(
      Classes.of(Class.SettingsRestart),
      p(Settings.restartText(written.restart.map(_.key))),
      if written.restartable == Page.Restartable(literal = true) then
        div(
          Classes.of(Class.Toolbar),
          button(
            typ := "button",
            Classes.of(Class.Btn, Class.BtnPrimary),
            "Restart the server now",
            disabled <-- restart.state.map(Sidebar.busy),
            onClick --> (_ => restart.run(()))
          ),
          span(
            Classes.bound(restart.state.map(Sidebar.statusClasses)),
            child.text <-- restart.state.map(Sidebar.line(answer => Settings.text(answer.notice)))
          )
        )
      else p(Classes.of(Class.Muted), "Restart it the way you started it.")
    )

  private def general(held: Entitlements, read: Request[Option[Field.Key], Page]): HtmlElement =
    div(
      Classes.of(Class.SettingsSection),
      sectionTag(
        Classes.of(Class.SettingsCard),
        Settings.head(
          "How the page looks",
          Some("The theme is kept on the server for every browser; map motion is kept in this page's address.")
        ),
        div(
          Classes.of(Class.SettingsCardBody),
          themeRow(held),
          Settings.choiceRow(
            title = "Map motion",
            name = "motion",
            MapMotion.values.toVector.map(motion => (motion.wire, motion.label)),
            hash.current.map(_.map.motion.wire),
            changeable = true,
            wire => MapMotion.read(wire).foreach(motion => hash.update(_.mapped(_.moving(motion))))
          )
        )
      ),
      StartPlace.card(page.signal, hash.current.map(_.map.camera), held, transport, read)
    )

  private def themeRow(held: Entitlements): HtmlElement =
    held
      .allowed[Permission.SettingsWrite]
      .fold(
        Settings.choiceRow(
          title = "Theme",
          name = "theme",
          Theme.values.toVector.map(choice => (Settings.text(choice.chosen), Settings.themeName(choice))),
          theme.signal.map(choice => Settings.text(choice.chosen)),
          changeable = false,
          _ => ()
        )
      ) { writable =>
        given Allowed[Permission.SettingsWrite] = writable
        val save = Request.of(SettingsOperations, SettingsOperations.Save, transport)
        Settings
          .choiceRow(
            title = "Theme",
            name = "theme",
            Theme.values.toVector.map(choice => (Settings.text(choice.chosen), Settings.themeName(choice))),
            theme.signal.map(choice => Settings.text(choice.chosen)),
            changeable = true,
            wire =>
              Theme.values.find(choice => Settings.text(choice.chosen) == wire).foreach { chosen =>
                theme.set(chosen)
                save.run(Theme.write(chosen))
              }
          )
          .amend(save.state --> Observer.empty)
      }

  private def keys(held: Entitlements, read: Request[Option[Field.Key], Page]): HtmlElement =
    div(
      Classes.of(Class.SettingsSection),
      child <-- page.signal.map {
        case None        => p(Classes.of(Class.Muted), "Loading…")
        case Some(found) =>
          val credentials = found.sections.flatMap(_.fields).filter(_.credential.isDefined)
          div(
            Classes.of(Class.SettingsSection),
            sectionTag(
              Classes.of(Class.SettingsCard),
              Settings.head(
                "Keys the plugins use",
                Some(
                  "Written in the settings file as a reference to where the key is kept — an environment variable " +
                    "of the server, or an entry of KeePassXC, 1Password or Bitwarden (turn that one on in Plugins). " +
                    "Histmersion never shows the key itself."
                )
              ),
              div(
                Classes.of(Class.SettingsCardBody),
                credentials
                  .filter(_.credential.exists(_.rule == Field.Credential.Rule.Reference))
                  .map(field => KeyReference.row(field, held, transport, page.signal, read))
              )
            ),
            sectionTag(
              Classes.of(Class.SettingsCard),
              Settings.head(
                "Keys kept in the server's environment",
                Some(
                  "These are the key itself, so they are never written into the settings file: set the environment " +
                    "variable named for each where the server is started."
                )
              ),
              div(
                Classes.of(Class.SettingsCardBody),
                credentials
                  .filter(_.credential.exists(_.rule == Field.Credential.Rule.FromEnvironment))
                  .map(KeyReference.environmentRow)
              )
            )
          )
      }
    )

  private def advanced(
      held: Entitlements,
      read: Request[Option[Field.Key], Page],
      access: SettingControl.Access
  ): HtmlElement =
    val draft = Var(Draft(Vector.empty, Map.empty))
    val busy = Var(false)
    val query = Var(Draft.Text(""))
    div(
      Classes.of(Class.SettingsSection),
      page.signal --> (_.foreach(found => draft.update(_.refreshed(found.sections.flatMap(_.fields))))),
      div(
        Classes.of(Class.AdvancedFilter),
        input(
          typ := "search",
          Classes.of(Class.Field),
          aria.label := "Find a setting",
          placeholder := "Find a setting: backups, timeout, map…",
          controlled(
            value <-- query.signal.map(Settings.text(_)),
            onInput.mapToValue --> (text => query.set(Draft.Text.entered(text)))
          )
        )
      ),
      child <-- page.signal.map {
        case None        => emptyNode
        case Some(found) =>
          div(
            Classes.of(Class.AdvancedFile, Class.Muted),
            found.file.fold("This server has no settings file.")(file => s"Settings file: ${Settings.text(file)}"),
            found.problems.map(problem => p(Classes.of(Class.Status, Class.StatusFailed), Settings.text(problem))),
            reloading(held, read)
          )
      },
      div(
        Classes.of(Class.AdvancedSave),
        saveBar(draft, busy, held, read, () => Write.LiteralConsent(literal = false))
      ),
      children <-- page.signal
        .map(_.toVector.flatMap(_.sections))
        .map(
          _.map(section => block(section, draft, busy.signal, access, query.signal))
        )
    )

  private def reloading(held: Entitlements, read: Request[Option[Field.Key], Page]): HtmlElement =
    held.allowed[Permission.SettingsWrite].fold[HtmlElement](span()) { writable =>
      given Allowed[Permission.SettingsWrite] = writable
      val reload = Request.of(SettingsOperations, SettingsOperations.Reload, transport)
      span(
        " ",
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnBare, Class.BtnSm),
          "Read the settings file again",
          disabled <-- reload.state.map(Sidebar.busy),
          onClick --> (_ => reload.run(()))
        ),
        reload.state --> {
          case Loaded.Ready(_) => read.run(None)
          case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
        },
        span(
          Classes.bound(reload.state.map(Sidebar.statusClasses)),
          child.text <-- reload.state.map(Sidebar.line[Written.ReloadReport](Settings.reloaded))
        )
      )
    }

  private def block(
      section: Page.Section,
      draft: Var[Draft],
      busy: Signal[Boolean],
      access: SettingControl.Access,
      query: Signal[Draft.Text]
  ): HtmlElement =
    val open = Var(false)
    val shown = section.fields.filter(_.credential.isEmpty)
    val prefix = s"${Settings.text(section.id)}."
    div(
      Classes.of(Class.AdvancedBlock),
      dataAttr("section") := Settings.text(section.id),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnBare, Class.AdvancedSummary),
        aria.expanded <-- open.signal.combineWith(query).map((opened, text) => Settings.opened(opened, text, shown)),
        onClick --> (_ => open.update(!_)),
        span(Classes.of(Class.AdvancedName), Settings.sectionName(Settings.text(section.id))),
        span(Classes.of(Class.Muted), s" · ${section.fields.size}"),
        Option
          .when(Settings.text(section.doc).nonEmpty)(
            span(Classes.of(Class.AdvancedDoc, Class.Muted), s" — ${Settings.text(section.doc)}")
          )
      ),
      children <-- open.signal.combineWith(query).map { (opened, text) =>
        if !Settings.opened(opened, text, shown) then Vector.empty
        else
          shown
            .filter(field => Settings.blank(text) || text.matches(field))
            .map(field =>
              SettingControl.element(
                field,
                draft,
                busy,
                access,
                SettingControl.relative(field.key).stripPrefix(prefix),
                None
              )
            )
      }
    )

object Settings:
  final case class Item(key: Field.Key, name: String, help: Option[String], missing: Option[Field])

  final case class Card(title: String, intro: Option[String], items: Vector[Item])

  object Card:
    def of(title: String, intro: Option[String], items: Vector[Option[Item]]): Card = Card(title, intro, items.flatten)

  def parsed[T](written: String)(using dom: DomValue[T]): Option[T] = dom.read(written).toOption

  def item(key: Field.Key, name: String, help: Option[String] = None): Option[Item] = Some(Item(key, name, help, None))

  def finderIds: Set[String] =
    Set("archive-org", "oa-unpaywall", "oa-core", "oa-openalex", "oa-landing", "pmc", "arxiv")

  def finder(plugin: PluginsReport.Entry): Boolean =
    plugin.provides.exists(provided => text(provided).startsWith("source-fetcher:")) || finderIds(text(plugin.id))

  def pluginFlag(plugin: PluginsReport.Entry, help: Option[String]): Option[Item] =
    val default =
      if plugin.enabled == PluginsReport.Enabled(literal = true) then Field.Value("true") else Field.Value("false")
    parsed[Field.Key](s"histmersion.plugins.${text(plugin.id)}.enabled").map(key =>
      Item(
        key,
        SettingControl.pluginName(text(plugin.id)),
        help,
        Some(
          Field(
            key,
            Field.Section("plugins"),
            Field.Kind.Flag,
            Field.Doc(""),
            default = Some(default),
            value = None,
            effective = Some(default),
            Field.Source.Default,
            None,
            None,
            None,
            None,
            resolved = None
          )
        )
      )
    )

  def pluginState(plugin: PluginsReport.Entry): String = plugin.state match
    case PluginsReport.State.Registered => "Working"
    case PluginsReport.State.Disabled   => "Turned off"
    case PluginsReport.State.Failed     =>
      s"Not working: ${plugin.errors.map(problem => text(problem.text)).mkString("; ")}"

  def provides(plugin: PluginsReport.Entry): Vector[String] =
    plugin.provides
      .map(provided => text(provided).takeWhile(_ != ':'))
      .distinct
      .map {
        case "source-fetcher"   => "Finds papers"
        case "media-collection" => "Pictures"
        case "event-catalogue"  => "Events"
        case "ai-provider"      => "An AI provider"
        case "secret-vault"     => "A password manager"
        case other              => SettingControl.humanize(other)
      }

  def cards(section: SettingsSection, report: Option[PluginsReport]): Vector[Card] =
    val listed = report.toVector.flatMap(_.plugins)
    section match
      case SettingsSection.Finders =>
        Vector(
          Card.of(
            "Your contact e-mail",
            Some(
              "Crossref, OpenAlex and Unpaywall ask the people who use them for an e-mail address, so that they can " +
                "write if something goes wrong. Histmersion sends it to those three services only — as the address " +
                "they ask for, in their own request — and to nothing else. Without it Unpaywall is not asked, and the " +
                "other two answer more slowly."
            ),
            Vector(
              item(
                Field.Key("histmersion.acquire.contact-email"),
                "E-mail address",
                Some("Leave it empty to stay anonymous.")
              )
            )
          ),
          Card.of(
            "Where to look for a paper's free copy",
            Some(
              "When you add a paper by its DOI, these places are asked in turn for an open-access copy. Turn off any " +
                "you do not want asked."
            ),
            listed.filter(finder).map(pluginFlag(_, None))
          )
        )
      case SettingsSection.Agents =>
        Vector(
          Card.of(
            "Research agents",
            None,
            Vector(
              item(Field.Key("histmersion.agents.enabled"), "Run research agents on this server"),
              item(Field.Key("histmersion.agents.max-concurrent-runs"), "Agent runs at once"),
              item(Field.Key("histmersion.agents.budgets.run-tokens"), "Tokens one run may use"),
              item(Field.Key("histmersion.agents.budgets.daily-usd"), "Money all runs together may spend a day (USD)")
            )
          ),
          Card.of(
            "AI providers",
            Some("Where each provider is reached, and how long one answer may take."),
            Vector(
              item(Field.Key("histmersion.agents.providers.anthropic.base-url"), "Anthropic: address"),
              item(
                Field.Key("histmersion.agents.providers.anthropic.timeout-seconds"),
                "Anthropic: time limit (seconds)"
              ),
              item(Field.Key("histmersion.agents.providers.openai.base-url"), "Openai: address"),
              item(Field.Key("histmersion.agents.providers.openai.timeout-seconds"), "Openai: time limit (seconds)"),
              item(Field.Key("histmersion.agents.providers.local.base-url"), "Local: address"),
              item(Field.Key("histmersion.agents.providers.local.timeout-seconds"), "Local: time limit (seconds)"),
              item(Field.Key("histmersion.agents.providers.claude-code.command"), "Claude Code: the claude command"),
              item(Field.Key("histmersion.agents.providers.codex.command"), "Codex: the codex command")
            )
          )
        )
      case SettingsSection.Calibre =>
        Vector(
          Card.of(
            "Calibre library",
            Some(
              "Calibre keeps the original of every book and paper. The command line (histmersion calibre …) reads " +
                "and fills this library on this computer; close the Calibre app while it writes."
            ),
            Vector(
              item(Field.Key("histmersion.cli.calibre.library-dir"), "Library folder"),
              item(Field.Key("histmersion.cli.calibre.calibredb"), "The calibredb command"),
              item(Field.Key("histmersion.cli.calibre.originals-dir"), "Folder of originals (optional)")
            )
          ),
          Card.of(
            "Files on the server",
            None,
            Vector(
              item(Field.Key("histmersion.converter.spool-dir"), "Where an upload is kept for reading again"),
              item(Field.Key("histmersion.backups.dir"), "Backups folder"),
              item(Field.Key("histmersion.bundles.dir"), "Exported collections folder")
            )
          )
        )
      case SettingsSection.Backups =>
        Vector(
          Card.of(
            "How many to keep",
            Some("Each backup is a full copy of the database; the oldest are deleted after a new one."),
            Vector(item(Field.Key("histmersion.backups.keep"), "Backups kept", Some("0 keeps every one.")))
          )
        )
      case SettingsSection.Plugins =>
        Vector(
          Card.of(
            "Built-in plugins",
            Some(
              "Turn a plugin on or off; the server applies it at once. A plugin that needs a key of your own " +
                "(Europeana, Smithsonian) works once the key is in Keys and passwords."
            ),
            listed.map(plugin => pluginFlag(plugin, Some((pluginState(plugin) +: provides(plugin)).mkString(" · "))))
          )
        )
      case SettingsSection.General | SettingsSection.Data | SettingsSection.Keys | SettingsSection.People |
          SettingsSection.Advanced | SettingsSection.Credits | SettingsSection.About =>
        Vector.empty

  def pluginCards(found: Option[Page]): Vector[Card] =
    found.toVector.flatMap(Sections.in(_, SettingsSection.Plugins)).flatMap { described =>
      val declared = described.fields.filterNot(field => text(field.key).endsWith(".enabled"))
      Option
        .when(declared.nonEmpty)(
          Card(
            SettingControl.pluginName(text(described.id)),
            None,
            declared.map(field => Item(field.key, SettingControl.nameOf(field.key), None, None))
          )
        )
        .toVector
    }

  def field(page: Page, item: Item): Option[Field] =
    page.sections
      .flatMap(_.fields)
      .find(_.key == item.key)
      .map(found => found.modify(_.default).setTo(found.default.orElse(item.missing.flatMap(_.default))))
      .orElse(item.missing)

  def fields(page: Page, card: Card): Vector[Field] = card.items.flatMap(field(page, _))

  def saveLabel(changes: Int): String =
    if changes == 0 then "Save" else if changes == 1 then "Save the change" else s"Save $changes changes"

  def written(draft: Draft, version: Page.Version, consent: Write.LiteralConsent): Write =
    Write(
      changes = draft.changes,
      version = Some(version),
      literalConsent = consent,
      reload = Write.Reload(literal = true)
    )

  def savedLine(written: Written): String =
    val reloadErrors = written.reload.toVector.flatMap(_.errors)
    if written.changed.isEmpty then "Nothing to save: the settings file already says so."
    else
      s"Saved in the settings file (${text(written.file)}). " +
        (if reloadErrors.isEmpty && written.restart.isEmpty then "It applies now." else "")

  def restartText(keys: Vector[Field.Key]): String =
    s"${if keys.size == 1 then "This setting takes" else "These settings take"} effect when the server restarts: " +
      keys.map(SettingControl.relative).mkString(", ") + "."

  def opened(opened: Boolean, query: Draft.Text, fields: Vector[Field]): Boolean =
    opened || !blank(query) && fields.exists(query.matches)

  def blank(query: Draft.Text): Boolean = text(query).trim.isEmpty

  def sectionName(id: String): String = Map(
    "db" -> "Database",
    "ui" -> "The web page",
    "cli" -> "The command line",
    "init" -> "First-run data",
    "agents" -> "AI agents",
    "acquire" -> "Finding sources",
    "basemap" -> "Background map",
    "config" -> "Reloading the settings",
    "runtime" -> "The bundled database and converter",
    "media" -> "Pictures",
    "places" -> "Places",
    "query" -> "Read-only queries"
  ).getOrElse(id, SettingControl.humanize(id))

  def themeName(theme: Theme): String = theme match
    case Theme.System => "Follow the system"
    case Theme.Light  => "Light"
    case Theme.Dark   => "Dark"

  def head(title: String, intro: Option[String]): HtmlElement =
    div(
      Classes.of(Class.SettingsCardHead),
      h2(Classes.of(Class.SettingsCardTitle), title),
      intro.map(text => p(Classes.of(Class.SettingsCardIntro), text))
    )

  def choiceRow(
      title: String,
      name: String,
      options: Vector[(String, String)],
      current: Signal[String],
      changeable: Boolean,
      choose: String => Unit
  ): HtmlElement =
    fieldSet(
      Classes.of(Class.SettingRow),
      dataAttr("choice") := name,
      legend(Classes.of(Class.SettingName), title),
      div(
        Classes.of(Class.SettingOptions),
        options.map((wire, caption) =>
          label(
            Classes.of(Class.SettingOption),
            input(
              typ := "radio",
              nameAttr := s"general-$name",
              value := wire,
              disabled := !changeable,
              controlled(checked <-- current.map(_ == wire), onClick.mapTo(wire) --> (chosen => choose(chosen)))
            ),
            " ",
            caption
          )
        )
      )
    )

  def notice(written: Written): HtmlElement =
    div(
      role := "status",
      p(Classes.of(Class.Status), savedLine(written)),
      Option.when(written.restart.nonEmpty)(p(Classes.of(Class.Status), restartText(written.restart.map(_.key)))),
      written.warnings.map(warning => p(Classes.of(Class.Status), text(warning))),
      written.reload.map(report => p(Classes.of(Class.Status), reloaded(report)))
    )

  def reloaded(report: Written.ReloadReport): String =
    if report.errors.nonEmpty then report.errors.map(text(_)).mkString("; ")
    else
      val restart = if report.restartOnly.isEmpty then ""
      else s" Restart needed for ${report.restartOnly.map(text(_)).mkString(", ")}."
      val warnings = report.warnings.map(text(_)).mkString("; ")
      s"Settings reloaded.$restart $warnings".trim

  def text[T](value: T)(using dom: DomValue[T]): String = dom.write(value)
