package com.histmersion.web.shell

import com.histmersion.api.kernel.operation.Permission
import com.histmersion.api.kernel.problem.Error
import com.histmersion.api.settings.instance.{Health, Info, InstanceOperations, Session}
import com.histmersion.kernel.boundary.dom.DomValue
import com.histmersion.web.kernel.entitlement.{Allowed, Entitlements}
import com.histmersion.web.kernel.request.{Fetcher, Loaded, PageBuild, Request}
import org.scalajs.dom.window
import com.histmersion.web.kernel.route.Router
import com.histmersion.web.kernel.style.Class
import com.raquo.laminar.api.L.*

final class Shell(router: Router[Route], transport: Fetcher, build: PageBuild):
  private val session: Request[Unit, Session] =
    Request.bootstrap(InstanceOperations, InstanceOperations.Session, transport)
  private val version: Request[Unit, Info] =
    Request.bootstrap(InstanceOperations, InstanceOperations.Version, transport)

  private val sessionSeen: Var[Loaded[Session]] = Var(Loaded.Idle)

  private val gate: KeyGate = KeyGate(transport)

  private val entitlements: Signal[Entitlements] =
    sessionSeen.signal.map(_.shown.fold(Entitlements.none)(Shell.entitlements))

  def element: HtmlElement =
    div(
      cls(Class.Shell.name),
      session.state --> sessionSeen.writer,
      updated,
      bar,
      navigation,
      mainTag(
        cls(Class.ShellMain.name),
        child <-- router.current.combineWith(sessionSeen.signal.map(Shell.locked).distinct).map { (route, locked) =>
          if locked then gate.element else page(route)
        }
      ),
      onMountCallback(_ =>
        session.run(())
        version.run(())
      )
    )

  private def updated: HtmlElement =
    div(
      cls(Class.BuildUpdated.name),
      cls(Class.IsOn.name) <-- build.updated,
      role := "alert",
      span("Histmersion was updated — reload to use the new version."),
      button(cls(Class.Btn.name), "Reload", onClick --> (_ => window.location.reload()))
    )

  private def bar: HtmlElement =
    headerTag(
      cls(Class.ShellBar.name),
      span(cls(Class.ShellBrand.name), "Histmersion"),
      div(
        cls(Class.Toolbar.name),
        div(cls(Class.BtnGroup.name), Route.Tab.values.toVector.map(tab => tabButton(tab))),
        span(child.text <-- version.state.map(Shell.versionLine), cls <-- version.state.map(Shell.statusClasses))
      )
    )

  private def tabButton(tab: Route.Tab): HtmlElement =
    button(
      cls(Class.Btn.name, Class.BtnToggle.name),
      cls(Class.IsCurrent.name) <-- router.current.map(_.tab.contains(tab)),
      tab.label,
      onClick --> (_ => router.go(tab.entry))
    )

  private def navigation: HtmlElement =
    navTag(
      cls(Class.ShellNav.name),
      children <-- router.current.map(current => current.tab.toVector.flatMap(_.sections).map(sectionButton))
    )

  private def sectionButton(route: Route): HtmlElement =
    button(
      cls(Class.Btn.name, Class.BtnToggle.name, Class.BtnBlock.name),
      cls(Class.IsCurrent.name) <-- router.current.map(_ == route),
      route.label,
      onClick --> (_ => router.go(route))
    )

  private def page(route: Route): HtmlElement = route match
    case Route.Settings(SettingsSection.About)                                                  => about
    case Route.Explore | Route.Library(_) | Route.Research(_) | Route.Settings(_) | Route.Setup => placeholder(route)

  private def placeholder(route: Route): HtmlElement =
    sectionTag(
      cls(Class.Panel.name),
      h2(cls(Class.PanelTitle.name), route.label),
      p(cls(Class.Status.name), "This page is not built yet.")
    )

  private def about: HtmlElement =
    sectionTag(
      cls(Class.Panel.name),
      h2(cls(Class.PanelTitle.name), "About"),
      child <-- entitlements.map(held =>
        held.allowed[Permission.InstanceRead].fold(Shell.refused)(allowed => Shell.health(allowed, transport))
      ),
      dl(
        cls(Class.Facts.name),
        dt("Acting as"),
        dd(child.text <-- sessionSeen.signal.map(_.shown.fold("…")(Shell.principal))),
        dt("Permissions"),
        dd(child.text <-- entitlements.map(Shell.permissions))
      )
    )

object Shell:
  private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

  def entitlements(session: Session): Entitlements =
    Entitlements.of(session.permissions.map(name => Permission.Name.lift.rewrapped(name)))

  def locked(loaded: Loaded[Session]): Boolean = loaded match
    case Loaded.Failed(error) => KeyGate.needed(error)
    case Loaded.Ready(_) | Loaded.Loading(_) | Loaded.Idle | Loaded.Unreachable(_) | Loaded.Garbled => false

  def principal(session: Session): String = session.principal match
    case Session.Principal.Local     => "this computer's owner"
    case Session.Principal.Person    => "a signed-in person"
    case Session.Principal.Anonymous => "an anonymous visitor"

  def permissions(held: Entitlements): String =
    val names = held.names.map(name => written(name))
    if names.isEmpty then "none" else names.mkString(", ")

  def versionLine(loaded: Loaded[Info]): String = loaded match
    case Loaded.Ready(info)    => s"${written(info.name)} ${written(info.version)}"
    case Loaded.Loading(_)     => "connecting…"
    case Loaded.Idle           => ""
    case Loaded.Unreachable(_) => "the server does not answer"
    case Loaded.Garbled        => "the server's answer could not be read"
    case Loaded.Failed(error)  => problem(error)

  def statusClasses(loaded: Loaded[Info]): Seq[String] = loaded match
    case Loaded.Ready(_) | Loaded.Idle                             => Seq(Class.Status.name)
    case Loaded.Loading(_)                                         => Seq(Class.Status.name, Class.StatusWaiting.name)
    case Loaded.Unreachable(_) | Loaded.Garbled | Loaded.Failed(_) => Seq(Class.Status.name, Class.StatusFailed.name)

  def problem(error: Error): String = written(error.problems.head.text)

  def refused: HtmlElement =
    p(cls(Class.Status.name, Class.StatusFailed.name), "Reading the server's state is not permitted.")

  def health(allowed: Allowed[Permission.InstanceRead], transport: Fetcher): HtmlElement =
    given Allowed[Permission.InstanceRead] = allowed
    val request = Request.of(InstanceOperations, InstanceOperations.Health, transport)
    p(
      cls(Class.Status.name),
      child.text <-- request.state.map(healthLine),
      onMountCallback(_ => request.run(()))
    )

  def healthLine(loaded: Loaded[Health]): String = loaded match
    case Loaded.Ready(health) =>
      val server = health.status match
        case Health.Status.Ok       => "The server answers"
        case Health.Status.Degraded => "The server answers, degraded"
      val database = health.db match
        case Health.Database.Ok          => "its database answers"
        case Health.Database.Unreachable => "its database does not answer"
      s"$server; $database."
    case Loaded.Loading(_) | Loaded.Idle => "Asking the server…"
    case Loaded.Unreachable(_)           => "The server does not answer."
    case Loaded.Garbled                  => "The server's answer could not be read."
    case Loaded.Failed(error)            => problem(error)
