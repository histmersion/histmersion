package com.histmersion
package web.settings

import api.data.backup.{Backup, BackupOperations}
import api.data.credits.CreditOperations
import api.data.diagnostics.{AboutOperations, AboutView}
import api.data.storage.{StorageOperations, StorageReport}
import api.kernel.Html
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.library.collections.{Collection, CollectionsOperations}
import api.plugins.{PluginsOperations, PluginsReport}
import api.settings.instance.{Health, UiConfig}
import kernel.boundary.text.Show.shown
import web.explore.{Delay, MapFoot}
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.{Classes, HtmlSink}
import web.kernel.request.{Encoding, Fetcher, Loaded, Request}
import web.shell.SettingsSection
import web.windows.WindowKey

import com.raquo.laminar.api.L.*

final class Installation(transport: Fetcher, open: WindowKey => Unit, baseCredits: Signal[Vector[String]]):
  def element(section: SettingsSection, held: Entitlements, config: UiConfig): HtmlElement = section match
    case SettingsSection.Plugins => added(held)
    case SettingsSection.Calibre => collections(held)
    case SettingsSection.Backups => backups(held, config)
    case SettingsSection.Credits => credits(held)
    case SettingsSection.About   => about(held)
    case SettingsSection.Keys    =>
      sectionTag(
        Classes.of(Class.SettingsCard),
        Settings.head(
          "This browser's key for making changes",
          Some(
            "When the server asks for a key, the key opens a session for this browser. It is not kept in browser storage."
          )
        ),
        div(
          Classes.of(Class.SettingsCardBody),
          p(
            Classes.of(Class.Muted),
            if held.allowed[Permission.SettingsWrite].isDefined then "This session may make changes."
            else "This session may not make changes yet."
          ),
          div(
            Classes.of(Class.Toolbar),
            button(typ := "button", Classes.of(Class.Btn), "Use a key", onClick --> (_ => open(WindowKey.ApiKey)))
          )
        )
      )
    case SettingsSection.General | SettingsSection.Data | SettingsSection.Finders | SettingsSection.Agents |
        SettingsSection.People | SettingsSection.Advanced =>
      span()

  private def added(held: Entitlements): HtmlElement =
    held.allowed[Permission.SettingsRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.SettingsRead] = allowed
      val report = Request.of(PluginsOperations, PluginsOperations.List, transport)
      sectionTag(
        Classes.of(Class.SettingsCard),
        Settings.head(
          "Added to this install",
          Some(
            "Plugins of your own are added on the command line (histmersion plugin add), which links them into the " +
              "server."
          )
        ),
        div(
          Classes.of(Class.SettingsCardBody),
          child <-- report.state.map(_.shown.fold[HtmlElement](span())(Installation.addedLines))
        ),
        onMountCallback(_ => report.run(()))
      )
    }

  private def collections(held: Entitlements): HtmlElement =
    held.allowed[Permission.LibraryRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.LibraryRead] = allowed
      val listed = Request.of(CollectionsOperations, CollectionsOperations.List, transport)
      sectionTag(
        Classes.of(Class.SettingsCard),
        Settings.head("Collections", Some("Whether the server reaches each collection it reads sources from.")),
        div(
          Classes.of(Class.SettingsCardBody),
          child <-- listed.state.map(_.shown.fold[HtmlElement](span()) { found =>
            div(
              found.map(collection =>
                div(
                  Classes.of(Class.DataRow),
                  div(
                    Classes.of(Class.DataWhat),
                    strong(Sidebar.written(collection.title)),
                    div(Classes.of(Class.Muted), Sidebar.written(collection.description))
                  ),
                  DataPage.state(
                    collection.reachable == Collection.Flag(literal = true),
                    if collection.reachable == Collection.Flag(literal = true) then "Reachable" else "Unreachable"
                  ),
                  div(
                    Classes.of(Class.DataActions),
                    collection.problems
                      .map(problem => p(Classes.of(Class.Status, Class.StatusFailed), Sidebar.written(problem.text)))
                  )
                )
              )
            )
          })
        ),
        onMountCallback(_ => listed.run(()))
      )
    }

  private def backups(held: Entitlements, config: UiConfig): HtmlElement =
    held.allowed[Permission.SettingsRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.SettingsRead] = allowed
      val list = Request.of(BackupOperations, BackupOperations.List, transport)
      val status = Request.of(BackupOperations, BackupOperations.Status, transport)
      val running = Var(false)
      sectionTag(
        Classes.of(Class.SettingsCard),
        Settings.head(
          "Backups",
          Some("To put one back, use the command line: histmersion restore. It replaces everything in the database.")
        ),
        div(
          Classes.of(Class.SettingsCardBody),
          held
            .allowed[Permission.DataBackup]
            .fold[HtmlElement](
              div(Classes.of(Class.PaneNote), "A key that may back up is needed to back up now.")
            ) { writable =>
              given Allowed[Permission.DataBackup] = writable
              val create = Request.of(BackupOperations, BackupOperations.Create, transport)
              div(
                create.state --> {
                  case Loaded.Ready(answer) =>
                    running.set(answer.state == Backup.State.Running)
                    list.run(())
                  case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
                },
                div(
                  Classes.of(Class.Toolbar),
                  button(
                    typ := "button",
                    Classes.of(Class.Btn, Class.BtnPrimary),
                    child.text <-- create.state
                      .combineWith(running.signal)
                      .map((loaded, going) => if Sidebar.busy(loaded) || going then "Backing up…" else "Back up now"),
                    disabled <-- create.state
                      .combineWith(running.signal)
                      .map((loaded, going) => Sidebar.busy(loaded) || going),
                    onClick --> (_ => create.run(()))
                  )
                ),
                p(
                  Classes.bound(create.state.map(Sidebar.statusClasses)),
                  role := "status",
                  child.text <-- create.state.map(Sidebar.line(Installation.backupLine))
                )
              )
            },
          p(
            Classes.bound(status.state.map(Sidebar.statusClasses)),
            child.text <-- status.state.map(Sidebar.line(Installation.backupLine))
          ),
          status.state --> {
            case Loaded.Ready(answer) =>
              running.set(answer.state == Backup.State.Running)
              if answer.state != Backup.State.Running then list.run(())
            case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
          },
          Delay.ticking(Delay.configured(config.jobPollMs)) --> (_ => if running.now() then status.run(())),
          child <-- list.state.map {
            case Loaded.Idle | Loaded.Loading(None) => p(Classes.of(Class.Muted), "Loading…")
            case loaded @ (Loaded.Loading(Some(_)) | Loaded.Ready(_) | Loaded.Failed(_) | Loaded.Garbled |
                Loaded.Unreachable(_)) =>
              loaded.shown.fold[HtmlElement](
                p(Classes.of(Class.Status, Class.StatusFailed), Sidebar.line[Vector[Backup.Info]](_ => "")(loaded))
              ) { found =>
                if found.isEmpty then p(Classes.of(Class.Muted), "No backup yet.")
                else
                  table(
                    Classes.of(Class.SettingsTable),
                    thead(tr(th("Made"), th("Size"), th("File"))),
                    tbody(
                      found.map(info =>
                        tr(
                          td(info.createdAt.shown.take(16).replace('T', ' ')),
                          td(Sidebar.written(info.bytes)),
                          td(Classes.of(Class.Muted), Sidebar.written(info.file), " ", Installation.archive(info.file))
                        )
                      )
                    )
                  )
              }
          }
        ),
        onMountCallback(_ => list.run(()))
      )
    }

  private def credits(held: Entitlements): HtmlElement =
    held.allowed[Permission.InstanceRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.InstanceRead] = allowed
      val listed = Request.of(CreditOperations, CreditOperations.List, transport)
      div(
        h2(Classes.of(Class.CreditsTitle), "The base map shown now"),
        p(HtmlSink(baseCredits.map(Installation.drawnNow)).bound),
        h2(Classes.of(Class.CreditsTitle), "Data sources"),
        p(
          Classes.of(Class.Muted),
          "The places, boundaries, events and base maps the map draws come from these datasets, under these licences."
        ),
        p(
          Classes.bound(listed.state.map(Sidebar.statusClasses)),
          child.text <-- listed.state.map(Sidebar.line(_ => ""))
        ),
        child <-- listed.state.map(_.shown.fold[HtmlElement](span()) { found =>
          table(
            Classes.of(Class.SettingsTable),
            thead(tr(th("Dataset"), th("Used for"), th("Licence"), th("Credit"))),
            tbody(
              found.values.map(credit =>
                tr(
                  td(a(href := Sidebar.written(credit.url), Sidebar.written(credit.name))),
                  td(Sidebar.written(credit.usedFor)),
                  td(
                    credit.licenceUrl.fold[HtmlElement](span(Sidebar.written(credit.licence)))(url =>
                      a(href := Sidebar.written(url), Sidebar.written(credit.licence))
                    )
                  ),
                  td(Sidebar.written(credit.credit))
                )
              )
            )
          )
        }),
        h2(Classes.of(Class.CreditsTitle), "Pictures"),
        p("Each picture shows its own author, licence and source beside it."),
        h2(Classes.of(Class.CreditsTitle), "Software"),
        p(
          "Histmersion is free software under the AGPL 3.0. The libraries, fonts and icons it ships are listed with " +
            "their licences in its NOTICE and THIRD-PARTY files."
        ),
        onMountCallback(_ => listed.run(()))
      )
    }

  def about(held: Entitlements): HtmlElement = held.allowed[Permission.SettingsRead].fold(Sidebar.refused) { allowed =>
    given Allowed[Permission.SettingsRead] = allowed
    val read = Request.of(AboutOperations, AboutOperations.Read, transport)
    div(
      div(
        Classes.of(Class.Toolbar),
        button(
          typ := "button",
          Classes.of(Class.Btn),
          "Refresh",
          disabled <-- read.state.map(Sidebar.busy),
          onClick --> (_ => read.run(()))
        )
      ),
      p(Classes.bound(read.state.map(Sidebar.statusClasses)), child.text <-- read.state.map(Sidebar.line(_ => ""))),
      child <-- read.state.map(_.shown.fold[HtmlElement](span())(Installation.aboutFacts)),
      onMountCallback(_ => read.run(()))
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
  def drawnNow(credits: Vector[String]): Html =
    if credits.isEmpty then Html.sanitised("No base map is drawn.") else MapFoot.markup(credits)

  final case class Row(shown: (String, String), detail: Option[String], depth: Int):
    def label: String = shown._1
    def value: String = shown._2

  final case class Section(title: String, rows: Vector[Row])

  def row(shown: (String, String)): Row = Row(shown, None, 0)

  def archive(file: Backup.File)(using Allowed[Permission.SettingsRead]): HtmlElement =
    Encoding.call(BackupOperations.operation(BackupOperations.Download), file).fold[HtmlElement](span()) { call =>
      a(Classes.of(Class.Btn, Class.BtnSm), href := call.path, "Download")
    }

  def leaseHolder(lease: Option[AboutView.About.AgentLease]): String =
    lease.fold("none (no server runs agents on this database)") { held =>
      s"held by ${Sidebar.written(held.owner)}" +
        (if held.thisServer == AboutView.About.Flag(literal = true) then " (this server)" else "") +
        (if held.expired == AboutView.About.Flag(literal = true) then s", expired at ${Sidebar.written(held.until)}"
         else s" until ${Sidebar.written(held.until)}")
    }

  def pluginState(plugin: PluginsReport.Entry): String = plugin.state match
    case PluginsReport.State.Registered => "Working"
    case PluginsReport.State.Disabled   => "Turned off"
    case PluginsReport.State.Failed     => "Not working"

  def addedLines(report: PluginsReport): HtmlElement =
    val warnings =
      report.warnings.map(problem => p(Classes.of(Class.Status, Class.StatusFailed), Sidebar.written(problem.text)))
    val missing =
      report.notInstalled.map(named => p(Classes.of(Class.Muted), s"Not installed: ${Sidebar.written(named.id)}"))
    div(
      p(Sidebar.written(PluginsReport.Installed.describe(report.set))),
      report.set.toVector.flatMap(_.jars).map(jar => p(Classes.of(Class.Muted), Sidebar.written(jar.file))),
      warnings,
      missing
    )

  def backupLine(status: Backup.Status): String =
    val state = status.state match
      case Backup.State.Running => "The backup goes on in the background"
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

  def sections(about: AboutView.About): Vector[Section] =
    val build = about.build
    val server = Section(
      "Server",
      Vector(
        row("Version" -> s"${Sidebar.written(about.name)} ${Sidebar.written(build.version)}"),
        row("Commit" -> build.gitCommit.fold("unknown")(Sidebar.written(_))),
        row("Licence" -> build.licence.fold("unknown")(Sidebar.written(_))),
        Row(
          "Source" -> build.sourceUrl.fold("unknown")(_ => "the code of this version"),
          build.sourceUrl.map(Sidebar.written(_)),
          0
        )
      )
    )
    val health = Section(
      "Health",
      Vector(
        row("Overall" -> (if about.health.status == Health.Status.Ok then "ok" else "degraded")),
        row("Database" -> (if about.health.db == Health.Database.Ok then "ok" else "unreachable")),
        row("Converter" -> about.health.converter.fold("not configured")(Sidebar.written(_))),
        row("Schema version" -> about.health.schemaVersion.fold("unknown")(Sidebar.written(_)))
      ) ++ about.health.warnings.map(warning => row("" -> Sidebar.written(warning)))
    )
    val jobs = Section(
      "Job queue",
      Vector(
        row("Queued" -> Sidebar.written(about.jobs.queued)),
        row("Running" -> Sidebar.written(about.jobs.running)),
        row("Failed" -> Sidebar.written(about.jobs.failed)),
        row("Agent lease" -> leaseHolder(about.agentLease))
      )
    )
    val store = about.counts.toVector.map(counts =>
      Section(
        "Store",
        Vector(
          row("Sources" -> Sidebar.written(counts.sources)),
          row("Findings" -> Sidebar.written(counts.findings)),
          row("Articles" -> Sidebar.written(counts.articles)),
          row("Events" -> Sidebar.written(counts.events)),
          row("Gazetteer places" -> Sidebar.written(counts.places)),
          row("Periods" -> Sidebar.written(counts.periods)),
          row("Period presets" -> Sidebar.written(counts.presets))
        )
      )
    )
    val stored = about.storage
    val storage = Option.when(stored.entries.nonEmpty || stored.problems.nonEmpty)(
      Section(
        "Storage",
        Option
          .when(stored.entries.nonEmpty)(
            row("In all" -> DataPage.human(DataPage.used(stored)))
          )
          .toVector ++ stored.entries.map(entry =>
          Row(
            Sidebar.written(entry.label) -> entry.bytes.fold("not measured")(bytes => Sidebar.written(bytes.human)),
            (entry.detail.map(Sidebar.written(_)).toVector ++ entry.path.map(Sidebar.written(_)).toVector)
              .reduceOption((a, b) => s"$a · $b"),
            if entry.within.isDefined then 1 else 0
          )
        ) ++ stored.volumes.map(volume =>
          Row(
            Sidebar.written(volume.id) -> s"${Sidebar.written(volume.freeBytes.human)} free",
            Some(s"of ${Sidebar.written(volume.totalBytes.human)}"),
            0
          )
        ) ++ stored.problems.map(problem => row("" -> Sidebar.written(problem)))
      )
    )
    val problems = Option.when(about.problems.nonEmpty)(
      Section(
        if about.problems.size == 1 then "Problem" else "Problems",
        about.problems.map(problem => row("" -> Sidebar.written(problem)))
      )
    )
    Vector(server, health, jobs) ++ store ++ storage.toVector ++ problems.toVector

  def health(section: String, found: Row): Option[Class] =
    Option.when(section == "Health" && (found.label == "Overall" || found.label == "Database"))(
      if found.value == "ok" then Class.HealthOk else Class.HealthDown
    )

  def aboutFacts(about: AboutView.About): HtmlElement =
    div(
      Classes.of(Class.AboutSections),
      sections(about).map(section =>
        div(
          h3(Classes.of(Class.AboutTitle), section.title),
          dl(
            Classes.of(Class.AboutRows),
            section.rows.flatMap(found =>
              Vector(
                dt(Classes.of((if found.depth > 0 then Vector(Class.AboutNested) else Vector.empty)*), found.label),
                dd(
                  if found.label == "Source" then
                    found.detail.fold[HtmlElement](span(found.value))(url => a(href := url, found.value))
                  else
                    Installation
                      .health(section.title, found)
                      .fold(span(found.value))(state =>
                        span(Classes.of(Class.AboutState, Class.AboutHealth, state), found.value)
                      )
                  ,
                  found.detail.map(text => span(Classes.of(Class.AboutDetail, Class.Muted), text))
                )
              )
            )
          )
        )
      )
    )
