package com.histmersion
package web.settings

import api.data.backup.{Backup, BackupOperations}
import api.data.credits.CreditOperations
import api.data.diagnostics.{AboutOperations, AboutView}
import api.data.storage.{StorageOperations, StorageReport}
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.library.collections.{Collection, CollectionsOperations}
import api.plugins.{PluginsOperations, PluginsReport}
import api.settings.instance.UiConfig
import kernel.boundary.text.Show.shown
import web.explore.Delay
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Encoding, Fetcher, Loaded, Request}
import web.shell.SettingsSection
import web.windows.WindowKey

import com.raquo.laminar.api.L.*

final class Installation(transport: Fetcher, open: WindowKey => Unit):
  def element(section: SettingsSection, held: Entitlements, config: UiConfig): HtmlElement = section match
    case SettingsSection.Plugins | SettingsSection.Finders => plugins(held)
    case SettingsSection.Calibre                           => collections(held)
    case SettingsSection.Backups                           => backups(held, config)
    case SettingsSection.Credits                           => credits(held)
    case SettingsSection.About                             => about(held)
    case SettingsSection.Keys                              =>
      Panels.card(
        "This browser's key",
        p("The key opens a session for this browser. It is not kept in browser storage."),
        button(typ := "button", Classes.of(Class.Btn), "Use a key", onClick --> (_ => open(WindowKey.ApiKey)))
      )
    case SettingsSection.People =>
      Panels.card(
        "One person, one key",
        p(
          "Histmersion has one owner. Access is determined by the server's network rules and the key used to open this session."
        ),
        p(Classes.of(Class.Status), "Individual accounts and role management are not available here.")
      )
    case SettingsSection.General | SettingsSection.Data | SettingsSection.Agents | SettingsSection.Advanced => span()

  private def plugins(held: Entitlements): HtmlElement =
    held.allowed[Permission.SettingsRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.SettingsRead] = allowed
      Panels.read("Plugins", Request.of(PluginsOperations, PluginsOperations.List, transport), ()) { report =>
        div(
          report.warnings
            .map(problem => p(Classes.of(Class.Status, Class.StatusFailed), Sidebar.written(problem.text))),
          report.plugins.map(plugin =>
            div(
              Classes.of(Class.SettingRow),
              strong(Sidebar.written(plugin.id)),
              p(Classes.of(Class.Status), Installation.pluginState(plugin)),
              p(Classes.of(Class.SettingDoc), plugin.provides.map(Sidebar.written(_)).mkString(" · ")),
              plugin.errors
                .map(problem => p(Classes.of(Class.Status, Class.StatusFailed), Sidebar.written(problem.text)))
            )
          )
        )
      }
    }

  private def collections(held: Entitlements): HtmlElement =
    held.allowed[Permission.LibraryRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.LibraryRead] = allowed
      Panels.read(
        "Collections and Calibre",
        Request.of(CollectionsOperations, CollectionsOperations.List, transport),
        ()
      ) { found =>
        div(
          p(
            "Calibre keeps originals on the server's computer. Set its library folder above; close the Calibre app while the command line writes to it."
          ),
          found.map(collection =>
            div(
              Classes.of(Class.SettingRow),
              strong(Sidebar.written(collection.title)),
              p(Classes.of(Class.SettingDoc), Sidebar.written(collection.description)),
              p(
                Classes.of(Class.Status),
                if collection.reachable == Collection.Flag(literal = true) then "Reachable"
                else "Unreachable"
              ),
              collection.problems
                .map(problem => p(Classes.of(Class.Status, Class.StatusFailed), Sidebar.written(problem.text)))
            )
          )
        )
      }
    }

  private def backups(held: Entitlements, config: UiConfig): HtmlElement =
    held.allowed[Permission.SettingsRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.SettingsRead] = allowed
      val list = Request.of(BackupOperations, BackupOperations.List, transport)
      val status = Request.of(BackupOperations, BackupOperations.Status, transport)
      val running = Var(false)
      div(
        Panels.read("Backups", list, ()) { found =>
          if found.isEmpty then p(Classes.of(Class.Status), "No backup yet.")
          else
            table(
              Classes.of(Class.SettingsTable),
              thead(tr(th("Made"), th("Size"), th("File"))),
              tbody(
                found.map(info =>
                  tr(
                    td(info.createdAt.shown),
                    td(Sidebar.written(info.bytes)),
                    td(Sidebar.written(info.file), Installation.archive(info.file))
                  )
                )
              )
            )
        },
        held.allowed[Permission.DataBackup].fold(emptyNode) { allowed =>
          given Allowed[Permission.DataBackup] = allowed
          val create = Request.of(BackupOperations, BackupOperations.Create, transport)
          div(
            Panels.action("Back up now", create, () => ())(Installation.backupLine),
            create.state --> {
              case Loaded.Ready(answer) =>
                running.set(answer.state == Backup.State.Running)
                list.run(())
              case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
            }
          )
        },
        Panels.status(status.state)(Installation.backupLine),
        status.state --> {
          case Loaded.Ready(answer) =>
            running.set(answer.state == Backup.State.Running)
            if answer.state != Backup.State.Running then list.run(())
          case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
        },
        Delay.ticking(Delay.configured(config.jobPollMs)) --> (_ => if running.now() then status.run(())),
        p(Classes.of(Class.Status), "Restore with the command line on the server. Restoring replaces the database.")
      )
    }

  private def credits(held: Entitlements): HtmlElement =
    held.allowed[Permission.InstanceRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.InstanceRead] = allowed
      Panels.read("Credits", Request.of(CreditOperations, CreditOperations.List, transport), ()) { credits =>
        div(
          credits.values.map(credit =>
            div(
              Classes.of(Class.SettingRow),
              a(href := Sidebar.written(credit.url), Sidebar.written(credit.name)),
              p(Sidebar.written(credit.usedFor)),
              p(Sidebar.written(credit.credit)),
              credit.licenceUrl.fold[HtmlElement](span(Sidebar.written(credit.licence)))(url =>
                a(href := Sidebar.written(url), Sidebar.written(credit.licence))
              )
            )
          )
        )
      }
    }

  def about(held: Entitlements): HtmlElement = held.allowed[Permission.SettingsRead].fold(Sidebar.refused) { allowed =>
    given Allowed[Permission.SettingsRead] = allowed
    Panels.read("About Histmersion", Request.of(AboutOperations, AboutOperations.Read, transport), ())(
      Installation.aboutFacts
    )
  }

  def storage(held: Entitlements): HtmlElement =
    held.allowed[Permission.SettingsRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.SettingsRead] = allowed
      Panels.read("Storage", Request.of(StorageOperations, StorageOperations.Read, transport), ())(
        Installation.storageFacts
      )
    }

object Installation:
  def archive(file: Backup.File)(using Allowed[Permission.SettingsRead]): HtmlElement =
    Encoding.call(BackupOperations.operation(BackupOperations.Download), file).fold[HtmlElement](span()) { call =>
      a(Classes.of(Class.Btn), href := call.path, "Download")
    }

  def leaseLine(lease: Option[AboutView.About.AgentLease]): String =
    lease.fold("Agent lease: none (no server runs agents on this database)") { held =>
      s"Agent lease: held by ${Sidebar.written(held.owner)}" +
        (if held.thisServer == AboutView.About.Flag(literal = true) then " (this server)" else "") +
        (if held.expired == AboutView.About.Flag(literal = true) then s", expired at ${Sidebar.written(held.until)}"
         else s" until ${Sidebar.written(held.until)}")
    }

  def pluginState(plugin: PluginsReport.Entry): String = plugin.state match
    case PluginsReport.State.Registered => "Working"
    case PluginsReport.State.Disabled   => "Turned off"
    case PluginsReport.State.Failed     => "Not working"

  def backupLine(status: Backup.Status): String =
    val state = status.state match
      case Backup.State.Running => "Backing up"
      case Backup.State.Done    => "Backed up"
      case Backup.State.Failed  => "Backup failed"
    s"$state: ${Sidebar.written(status.file)}${status.problems.fold("")(_.toVector.map(problem => Sidebar.written(problem.text)).mkString(" · ", "; ", ""))}"

  def storageFacts(report: StorageReport): HtmlElement =
    div(
      report.entries.map(entry =>
        p(
          Classes.of(Class.Status),
          s"${Sidebar.written(entry.label)}: ${entry.bytes.fold("not measured")(bytes => Sidebar.written(bytes.human))}${entry.detail
              .fold("")(detail => s" · ${Sidebar.written(detail)}")}"
        )
      ),
      report.volumes.map(volume =>
        p(Classes.of(Class.Status), s"${Sidebar.written(volume.id)}: ${Sidebar.written(volume.freeBytes.human)} free")
      ),
      report.problems.map(problem => p(Classes.of(Class.Status, Class.StatusFailed), Sidebar.written(problem)))
    )

  def aboutFacts(about: AboutView.About): HtmlElement =
    div(
      p(s"${Sidebar.written(about.name)} ${Sidebar.written(about.build.version)}"),
      about.build.gitCommit.map(commit => p(Classes.of(Class.Muted), Sidebar.written(commit))),
      about.build.licence.map(licence => p(Sidebar.written(licence))),
      about.build.sourceUrl.map(url => a(href := Sidebar.written(url), "Source code")),
      about.counts.map(counts =>
        p(
          Classes.of(Class.Status),
          s"${Sidebar.written(counts.sources)} sources · ${Sidebar.written(counts.findings)} findings · ${Sidebar.written(counts.articles)} articles · ${Sidebar.written(counts.events)} events · ${Sidebar.written(counts.places)} places · ${Sidebar.written(counts.periods)} periods"
        )
      ),
      p(
        Classes.of(Class.Status),
        s"Jobs: ${Sidebar.written(about.jobs.queued)} queued · ${Sidebar.written(about.jobs.running)} running · ${Sidebar.written(about.jobs.failed)} failed"
      ),
      p(Classes.of(Class.Status), Installation.leaseLine(about.agentLease)),
      about.problems.map(problem => p(Classes.of(Class.Status, Class.StatusFailed), Sidebar.written(problem))),
      storageFacts(about.storage)
    )
