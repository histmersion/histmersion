package com.histmersion
package web.library

import api.kernel.operation.Permission
import api.kernel.style.{Class, Token}
import api.kernel.time.Year
import api.library.{Citekey, LibraryOperations}
import api.library.citations.{Edge, Neighbor}
import api.library.findings.Finding
import api.library.sources.Source
import api.personal.Target
import api.research.articles.{Article, ArticleOperations, Slug}
import kernel.Newtype
import kernel.boundary.dom.DomValue
import web.explore.Rows
import web.explore.Rows.*
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.map.{Latitude, Longitude, Position}
import web.kernel.markup.Classes
import web.kernel.request.{Call, Fetcher, Loaded, Request}
import web.shell.Preview
import web.widgets.{Icon, StatusBadge}
import web.windows.WindowKey

import com.raquo.laminar.api.L.*
import io.github.iltotore.iron.constraint.any.Pure
import org.scalajs.dom.{document, window}

final class ReadingPane(
    transport: Fetcher,
    personal: MyLibrary^,
    named: (WindowKey, WindowKey.Caption) => Unit = (_, _) => (),
    changed: EventStream[Citekey] = EventStream.empty,
    saved: Citekey => Unit = _ => ()
):
  private def open(key: WindowKey): Unit = personal.pin(key)
  private val pages = PageWindow(transport, personal, named, changed)

  def pane(key: WindowKey, held: Entitlements, row: Option[TableRow]): HtmlElement =
    div(
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnGhost, Class.BtnSm, Class.ReadingBack),
        "← Back to list",
        onClick --> (_ => personal.unchoose())
      ),
      reading(key, held, row)
    )

  private def reading(key: WindowKey, held: Entitlements, row: Option[TableRow]): HtmlElement = key match
    case WindowKey.Source(citekey) =>
      held.allowed[Permission.LibraryRead].fold(Sidebar.refused)(source(citekey, held, _, ReadingPane.Place.Pane, row))
    case WindowKey.Article(slug) =>
      held.allowed[Permission.ResearchRead].fold(Sidebar.refused)(article(slug, held, _, ReadingPane.Place.Pane, row))
    case WindowKey.Graph(_) | WindowKey.EditSource(_) | WindowKey.Jobs | WindowKey.Upload | WindowKey.UploadFor(_) |
        WindowKey.Acquire | WindowKey.Tasks | WindowKey.Log | WindowKey.ApiKey | WindowKey.About | WindowKey.Runs |
        WindowKey.Models | WindowKey.Approvals | WindowKey.Goals | WindowKey.GoalBoard | WindowKey.GoalPage(_) |
        WindowKey.Merge | WindowKey.Managers | WindowKey.Run(_) | WindowKey.Manager(_) =>
      div()

  def element(key: WindowKey, held: Entitlements): HtmlElement = key match
    case WindowKey.Source(citekey) =>
      held.allowed[Permission.LibraryRead].fold(Sidebar.refused)(_ => pages.source(citekey, held))
    case WindowKey.Article(slug) =>
      held.allowed[Permission.ResearchRead].fold(Sidebar.refused)(_ => pages.article(slug))
    case WindowKey.Graph(citekey)      => held.allowed[Permission.LibraryRead].fold(Sidebar.refused)(graph(citekey, _))
    case WindowKey.EditSource(citekey) =>
      held.allowed[Permission.LibraryRead].fold(Sidebar.refused)(editing(citekey, held, _))
    case WindowKey.Jobs | WindowKey.Upload | WindowKey.UploadFor(_) | WindowKey.Acquire | WindowKey.Tasks |
        WindowKey.Log | WindowKey.ApiKey | WindowKey.About | WindowKey.Runs | WindowKey.Models | WindowKey.Approvals |
        WindowKey.Goals | WindowKey.GoalBoard | WindowKey.GoalPage(_) | WindowKey.Merge | WindowKey.Managers |
        WindowKey.Run(_) | WindowKey.Manager(_) =>
      div()

  private def actions(
      key: WindowKey,
      item: Target,
      caption: Target.Title,
      page: String,
      held: Entitlements,
      place: ReadingPane.Place,
      byline: Option[MyLibrary.Byline],
      view: FindingsView
  ): HtmlElement =
    val presented = key match
      case WindowKey.Article(slug)   => Some(Preview.Item.Article(slug))
      case WindowKey.Source(citekey) => Some(Preview.Item.Source(citekey))
      case WindowKey.Graph(_) | WindowKey.EditSource(_) | WindowKey.Jobs | WindowKey.Upload | WindowKey.UploadFor(_) |
          WindowKey.Acquire | WindowKey.Tasks | WindowKey.Log | WindowKey.ApiKey | WindowKey.About | WindowKey.Runs |
          WindowKey.Models | WindowKey.Approvals | WindowKey.Goals | WindowKey.GoalBoard | WindowKey.GoalPage(_) |
          WindowKey.Merge | WindowKey.Managers | WindowKey.Run(_) | WindowKey.Manager(_) =>
        None
    val more: Vector[HtmlElement] = key match
      case WindowKey.Source(citekey) if place == ReadingPane.Place.Window =>
        Vector(
          button(typ := "button", Classes.of(Class.Btn), "Graph", onClick --> (_ => open(WindowKey.Graph(citekey))))
        ) ++ held
          .allowed[Permission.LibraryWrite]
          .map(_ =>
            button(
              typ := "button",
              Classes.of(Class.Btn),
              "Edit source",
              onClick --> (_ => open(WindowKey.EditSource(citekey)))
            )
          )
          .toVector
      case WindowKey.Source(_) | WindowKey.Article(_) | WindowKey.Graph(_) | WindowKey.EditSource(_) | WindowKey.Jobs |
          WindowKey.Upload | WindowKey.UploadFor(_) | WindowKey.Acquire | WindowKey.Tasks | WindowKey.Log |
          WindowKey.ApiKey | WindowKey.About | WindowKey.Runs | WindowKey.Models | WindowKey.Approvals |
          WindowKey.Goals | WindowKey.GoalBoard | WindowKey.GoalPage(_) | WindowKey.Merge | WindowKey.Managers |
          WindowKey.Run(_) | WindowKey.Manager(_) =>
        Vector.empty
    div(
      Classes.of(Class.ReadingActions),
      personal.marking(item, caption, held),
      personal.menu.button(
        s"More: ${LibraryPage.written(caption)}",
        MyLibrary.Item(item, page, caption, byline)
      ),
      div(
        Classes.of(Class.BtnGroup, Class.ReadingActs),
        a(
          Classes.of(Class.Btn, Class.BtnSm),
          href := "/explore",
          Icon.FoldedMap.element,
          "Show on the map",
          onClick --> { event =>
            if LibraryLists.plain(event) then
              event.preventDefault()
              personal.showMap(presented, FindingsView.camera(view, ReadingPane.screen))
          }
        ),
        a(
          Classes.of(Class.Btn, Class.BtnSm),
          href := page,
          target := "_blank",
          rel := "noopener",
          Icon.NewTab.element,
          "Open in a new tab"
        ),
        place match
          case ReadingPane.Place.Pane =>
            button(
              typ := "button",
              Classes.of(Class.Btn, Class.BtnSm),
              "Pin as window",
              title := "Keep it open in a window over the other pages",
              onClick --> (_ => open(key))
            )
          case ReadingPane.Place.Window => emptyNode
        ,
        more
      )
    )

  private def head(shown: ReadingHead): HtmlElement =
    div(
      Classes.of(Class.ReadingHead),
      Option.when(shown.what.nonEmpty)(p(Classes.of(Class.ReadingWhat), shown.what)),
      h1(Classes.of(Class.ReadingTitle), shown.title),
      Option.when(shown.authors.nonEmpty)(p(Classes.of(Class.ReadingAuthors), shown.authors)),
      Option.when(shown.status.isDefined || shown.period.nonEmpty || shown.regions.nonEmpty)(
        p(
          Classes.of(Class.ReadingFacts),
          shown.status.map(StatusBadge(_)),
          Option.when(shown.period.nonEmpty)(span(Classes.of(Class.LibPeriod), shown.period)),
          Option.when(shown.regions.nonEmpty)(span(Classes.of(Class.ReadingRegions), shown.regions))
        )
      ),
      shown.summary.map(summary => p(Classes.of(Class.Reading, Class.ReadingSummary), summary)),
      shown.created.map(created => p(Classes.of(Class.ItemProvenance, Class.Muted), created))
    )

  private def source(
      citekey: Citekey,
      held: Entitlements,
      allowed: Allowed[Permission.LibraryRead],
      place: ReadingPane.Place,
      row: Option[TableRow]
  ): HtmlElement =
    given Allowed[Permission.LibraryRead] = allowed
    val request = Request.of(LibraryOperations, LibraryOperations.ShowSource, transport)
    val asked = (citekey, Source.WithBody(literal = false))
    val item = MyLibrary.source(citekey)
    val page = ReadingPane.path(citekey)
    div(
      Classes.of(Class.ReadingItem),
      dataAttr("key") := LibraryPage.written(citekey),
      changed.filter(_ == citekey) --> (_ => request.run(asked)),
      child <-- request.state.map(_.shown).distinct.map {
        case None =>
          div(
            Classes.of(Class.ReadingBody),
            row.map(listed => head(ReadingHead.of(listed))),
            p(
              Classes.bound(request.state.map(Sidebar.statusClasses)),
              child.text <-- request.state.map(Sidebar.line[Source.Shown](_ => "Loading…"))
            )
          )
        case Some(shown) =>
          val detail = shown.source
          val title = Target.Title.lift.rewrapped(detail.title)
          val authors = detail.authors.map(LibraryPage.written(_))
          val byline = Vector(TableRow.authors(authors), detail.year.fold("")(LibraryPage.written(_)))
            .filter(_.nonEmpty)
            .mkString(", ")
          div(
            onMountCallback(_ => named(WindowKey.Source(citekey), WindowKey.Caption.lift.rewrapped(detail.title))),
            personal.menu.on(
              s"Actions: ${LibraryPage.written(detail.title)}",
              MyLibrary.Item(item, page, title, MyLibrary.present[MyLibrary.Byline](byline))
            ),
            actions(
              WindowKey.Source(citekey),
              item,
              title,
              page,
              held,
              place,
              MyLibrary.present[MyLibrary.Byline](byline),
              ReadingPane.view(shown.findings)
            ),
            div(
              Classes.of(Class.ReadingBody),
              head(ReadingHead.of(detail)),
              findings(citekey, shown.findings),
              personal.notes(item, held),
              links(citekey, held)
            )
          )
      },
      onMountCallback(_ => request.run(asked))
    )

  private def findings(citekey: Citekey, all: Vector[Finding]): HtmlElement =
    val limit = ReadingPane.limit[Rows](Token.ReadingFindings)
    val first = limit.fold(all)(all.firstOf)
    if all.isEmpty then div()
    else
      div(
        Classes.of(Class.ReadingFindings),
        h2(Classes.of(Class.ReadingSubtitle), s"Findings · ${all.size}"),
        ul(first.map { finding =>
          val period = Year.span(start = finding.periodStart, end = finding.periodEnd)
          li(
            Classes.of(Class.ReadingFinding),
            LibraryPage.written(finding.claim),
            Option.when(period.nonEmpty)(span(Classes.of(Class.LibPeriod), s" $period")),
            finding.regionName
              .map(LibraryPage.written(_))
              .filter(_.trim.nonEmpty)
              .map(region => span(Classes.of(Class.Muted), s" · ${TableRow.labelled(region)}"))
          )
        }),
        Option.when(first.size < all.size)(
          a(
            Classes.of(Class.ReadingAllFindings),
            href := s"${ReadingPane.path(citekey)}#findings",
            s"All ${all.size} findings"
          )
        )
      )

  private def links(citekey: Citekey, held: Entitlements)(using Allowed[Permission.LibraryRead]): HtmlElement =
    val page = ReadingPane.path(citekey)
    val neighbors = Request.of(LibraryOperations, LibraryOperations.Neighbors, transport)
    val counts = neighbors.state.map(_.shown.map(CitationCounts.of))
    navTag(
      Classes.of(Class.ReadingLinks),
      aria.label := "More about this source",
      a(href := s"$page?full=true", "Read the full text"),
      child <-- counts.map(found =>
        ReadingPane.counted(
          link = s"$page#cites",
          text = s"What it cites (${found.fold("…")(_.cites.toString)})",
          count = found.map(_.cites)
        )
      ),
      child <-- counts.map(found =>
        ReadingPane
          .counted(
            link = s"$page#cited-by",
            text = s"Who answers it (${found.fold("…")(_.answers.toString)})",
            count = found.map(_.answers)
          )
          .amend(title := "The sources that challenge, refute, update or supersede it")
      ),
      held.allowed[Permission.ResearchRead].fold(emptyNode) { allowed =>
        given Allowed[Permission.ResearchRead] = allowed
        val articles = Request.of(ArticleOperations, ArticleOperations.SourceArticles, transport)
        span(
          child <-- articles.state.map {
            case Loaded.Ready(found) =>
              ReadingPane.counted(
                link = s"$page#cited-by",
                text = CitationCounts.articles(found.size),
                count = Some(found.size)
              )
            case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) =>
              emptyNode
          },
          onMountCallback(_ => articles.run(citekey))
        )
      },
      onMountCallback(_ => neighbors.run((citekey, List.empty[Edge.Kind])))
    )

  private def article(
      slug: Slug,
      held: Entitlements,
      allowed: Allowed[Permission.ResearchRead],
      place: ReadingPane.Place,
      listed: Option[TableRow]
  ): HtmlElement =
    given Allowed[Permission.ResearchRead] = allowed
    val request = Request.of(ArticleOperations, ArticleOperations.GetArticle, transport)
    val item = MyLibrary.article(slug)
    val page = ReadingPane.articlePath(slug)
    div(
      Classes.of(Class.ReadingItem),
      dataAttr("key") := LibraryPage.written(slug),
      child <-- request.state.map(_.shown).distinct.map {
        case None =>
          div(
            Classes.of(Class.ReadingBody),
            listed.map(known => head(ReadingHead.of(known))),
            p(
              Classes.bound(request.state.map(Sidebar.statusClasses)),
              child.text <-- request.state.map(Sidebar.line[Article.Shown](_ => "Loading…"))
            )
          )
        case Some(shown) =>
          val row = shown.article
          val title = Target.Title.lift.rewrapped(row.title)
          val opening = ReadingPane
            .limit[ReadingPane.Opening](Token.ReadingOpening)
            .flatMap(limit =>
              ArticleOpening
                .of(LibraryPage.written(Article.Body.withoutSources(row.body)), ReadingPane.Opening.size(limit))
            )
            .filterNot(found => row.summary.exists(summary => LibraryPage.written(summary).trim == found.text))
          div(
            onMountCallback(_ => named(WindowKey.Article(slug), WindowKey.Caption.lift.rewrapped(row.title))),
            personal.menu
              .on(s"Actions: ${LibraryPage.written(row.title)}", MyLibrary.Item(item, page, title, None)),
            actions(WindowKey.Article(slug), item, title, page, held, place, None, FindingsView(Vector.empty)),
            div(
              Classes.of(Class.ReadingBody),
              head(ReadingHead.of(row)),
              personal.notes(item, held),
              opening.map(found => p(Classes.of(Class.Reading, Class.ReadingOpening), found.text)),
              navTag(
                Classes.of(Class.ReadingLinks),
                aria.label := "More about this article",
                a(href := page, "Read the article"),
                ReadingPane.counted(
                  link = s"$page#sources-cited",
                  text = s"Sources cited (${shown.sourcesCited.size})",
                  count = Some(shown.sourcesCited.size)
                )
              ),
              place match
                case ReadingPane.Place.Window =>
                  ul(
                    shown.sourcesCited.map(cited =>
                      li(
                        button(
                          typ := "button",
                          Classes.of(Class.Btn),
                          cited.title.fold(LibraryPage.written(cited.citekey))(LibraryPage.written(_)),
                          onClick --> (_ => open(WindowKey.Source(cited.citekey)))
                        )
                      )
                    )
                  )
                case ReadingPane.Place.Pane => emptyNode
            )
          )
      },
      onMountCallback(_ => request.run((slug, Article.Brief(literal = false), None)))
    )

  private def graph(citekey: Citekey, allowed: Allowed[Permission.LibraryRead]): HtmlElement =
    given Allowed[Permission.LibraryRead] = allowed
    val request = Request.of(LibraryOperations, LibraryOperations.ShowGraph, transport)
    ReadingPane.read(request, (citekey, None)) { graph =>
      div(
        h2("Citation graph"),
        ul(
          graph.nodes.map(node =>
            li(
              button(
                Classes.of(Class.Btn),
                node.title.fold(LibraryPage.written(node.id))(LibraryPage.written(_)),
                onClick --> (_ => open(WindowKey.Source(node.id)))
              )
            )
          )
        ),
        ul(
          graph.links.map(link =>
            li(LibraryPage.written(link.source), " → ", LibraryPage.written(link.target), " · ", link.kind.toString)
          )
        )
      )
    }

  private def editing(citekey: Citekey, held: Entitlements, allowed: Allowed[Permission.LibraryRead]): HtmlElement =
    given Allowed[Permission.LibraryRead] = allowed
    val request = Request.of(LibraryOperations, LibraryOperations.ShowSource, transport)
    ReadingPane.read(request, (citekey, Source.WithBody(literal = false)))(shown =>
      held
        .allowed[Permission.LibraryWrite]
        .fold(Sidebar.refused)(writing =>
          SourceEditor(
            source = shown.source,
            reading = allowed,
            writing = writing,
            transport = transport,
            open = personal.pin,
            named = named,
            saved = saved
          ).element
        )
    )

object ReadingPane:
  enum Place derives CanEqual:
    case Pane, Window

  private[library] def limit[A](token: Token)(using dom: DomValue[A]): Option[A] =
    dom.read(window.getComputedStyle(document.documentElement).getPropertyValue(s"--${token.name}").trim).toOption

  private[library] def pixels(token: Token): Double =
    summon[DomValue[FindingsView.Measure]]
      .read(
        window.getComputedStyle(document.documentElement).getPropertyValue(s"--${token.name}").trim.stripSuffix("px")
      )
      .toOption
      .fold(0.0)(FindingsView.Measure.value)

  type Opening = Opening.T
  object Opening extends Newtype[Int, Pure]:
    def size(limit: Opening): Int = unwrap(limit)

  def path(citekey: Citekey): String = s"/source/${Call.component(LibraryPage.written(citekey))}"
  def articlePath(slug: Slug): String = s"/article/${Call.component(LibraryPage.written(slug))}"

  def view(findings: Vector[Finding]): FindingsView =
    FindingsView(
      findings.flatMap(finding =>
        finding.lat
          .zip(finding.lon)
          .map((latitude, longitude) =>
            Position(Latitude.lift.rewrapped(latitude), Longitude.lift.rewrapped(longitude))
          )
      )
    )

  private def screen: FindingsView.Screen =
    FindingsView.Screen(
      width = window.innerWidth - pixels(Token.FiltersW) - pixels(Token.SidebarW),
      height = window.innerHeight - pixels(Token.FitChrome),
      padding = pixels(Token.FitPadding),
      deepest = pixels(Token.FitMaxZoom)
    )

  def counted(link: String, text: String, count: Option[Int]): HtmlElement =
    if count.exists(_ > 0) then a(href := link, text) else span(Classes.of(Class.ReadingNone), text)

  def read[I, O](request: Request[I, O], input: I)(render: O => HtmlElement): HtmlElement = div(
    p(
      Classes.bound(request.state.map(Sidebar.statusClasses)),
      child.text <-- request.state.map(Sidebar.line[O](_ => ""))
    ),
    child <-- request.state.map(_.shown.map(render).getOrElse(div())),
    onMountCallback(_ => request.run(input))
  )

  def answering(neighbor: Neighbor): Boolean =
    neighbor.direction match
      case Edge.Direction.Out => neighbor.kind == Edge.Kind.SupersededBy
      case Edge.Direction.In  =>
        Set(Edge.Kind.Challenges, Edge.Kind.Refutes, Edge.Kind.Updates, Edge.Kind.Supersedes).contains(neighbor.kind)
