package com.histmersion
package web.library

import api.kernel.Markdown
import api.kernel.operation.Permission
import api.kernel.style.{Class, Token}
import api.library.{Citekey, LibraryOperations}
import api.library.citations.{Edge, Neighbor}
import api.library.sources.Source
import api.personal.Target
import api.research.articles.{Article, ArticleOperations, Slug}
import kernel.Newtype
import kernel.boundary.dom.DomValue
import web.explore.Rows
import web.explore.Rows.*
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.{Classes, HtmlSink}
import web.kernel.request.{Call, Fetcher, Request}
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

  def element(key: WindowKey, held: Entitlements): HtmlElement = key match
    case WindowKey.Source(citekey) =>
      held.allowed[Permission.LibraryRead].fold(Sidebar.refused)(source(citekey, held, _))
    case WindowKey.Article(slug)  => held.allowed[Permission.ResearchRead].fold(Sidebar.refused)(article(slug, held, _))
    case WindowKey.Graph(citekey) => held.allowed[Permission.LibraryRead].fold(Sidebar.refused)(graph(citekey, _))
    case WindowKey.EditSource(citekey) =>
      held.allowed[Permission.LibraryRead].fold(Sidebar.refused)(editing(citekey, held, _))
    case WindowKey.Jobs | WindowKey.Upload | WindowKey.Acquire | WindowKey.Tasks | WindowKey.Log | WindowKey.ApiKey |
        WindowKey.About | WindowKey.Runs | WindowKey.Models | WindowKey.Approvals | WindowKey.Goals |
        WindowKey.GoalPage(_) | WindowKey.Merge | WindowKey.Managers | WindowKey.Run(_) | WindowKey.Manager(_) =>
      div()

  private def source(citekey: Citekey, held: Entitlements, allowed: Allowed[Permission.LibraryRead]): HtmlElement =
    given Allowed[Permission.LibraryRead] = allowed
    val request = Request.of(LibraryOperations, LibraryOperations.ShowSource, transport)
    div(
      changed.filter(_ == citekey) --> (_ => request.run((citekey, Source.WithBody(literal = false)))),
      ReadingPane.read(request, (citekey, Source.WithBody(literal = false))) { shown =>
        val source = shown.source
        val findings = ReadingPane.limit[Rows](Token.ReadingFindings).fold(shown.findings)(shown.findings.firstOf)
        articleTag(
          Classes.of(Class.ReadingItem),
          onMountCallback(_ => named(WindowKey.Source(citekey), WindowKey.Caption.lift.rewrapped(source.title))),
          h2(LibraryPage.written(source.title)),
          p(
            Classes.of(Class.HitMeta),
            source.authors.map(LibraryPage.written(_)).mkString(", "),
            " · ",
            source.year.fold("")(_.reckoned),
            " · ",
            source.status.toString
          ),
          p(
            Classes.of(Class.Muted),
            LibraryLists.period(from = source.periodStart, to = source.periodEnd),
            " · ",
            source.regions.map(LibraryPage.written(_)).mkString(", ")
          ),
          div(
            Classes.of(Class.Toolbar),
            a(
              Classes.of(Class.Btn),
              href := ReadingPane.path(citekey),
              target := "_blank",
              rel := "noopener",
              "Open in a new tab"
            ),
            button(Classes.of(Class.Btn), "Pin as window", onClick --> (_ => open(WindowKey.Source(citekey)))),
            button(Classes.of(Class.Btn), "Graph", onClick --> (_ => open(WindowKey.Graph(citekey)))),
            held
              .allowed[Permission.LibraryWrite]
              .fold(emptyNode)(_ =>
                button(Classes.of(Class.Btn), "Edit source", onClick --> (_ => open(WindowKey.EditSource(citekey))))
              )
          ),
          personal.item(MyLibrary.source(citekey), Target.Title.lift.rewrapped(source.title), held),
          personal.actions(
            WindowKey.Source(citekey),
            Target.Title.lift.rewrapped(source.title),
            held,
            byline = MyLibrary.present[MyLibrary.Byline](source.authors.map(LibraryPage.written(_)).mkString(", "))
          ),
          source.summary.map(summary =>
            div(Classes.of(Class.ReadingText), HtmlSink(Val(NoteMarkup.of(summary))).bound)
          ),
          h3(s"Findings · ${shown.findings.size}"),
          ul(findings.map(finding => li(LibraryPage.written(finding.claim)))),
          Option.when(findings.size < shown.findings.size)(
            a(Classes.of(Class.Btn), href := s"${ReadingPane.path(citekey)}#findings", "All findings")
          ),
          source.notes.map(notes => div(Classes.of(Class.ReadingText), HtmlSink(Val(NoteMarkup.of(notes))).bound)),
          citations(citekey, held)
        )
      }
    )

  private def article(slug: Slug, held: Entitlements, allowed: Allowed[Permission.ResearchRead]): HtmlElement =
    given Allowed[Permission.ResearchRead] = allowed
    val request = Request.of(ArticleOperations, ArticleOperations.GetArticle, transport)
    ReadingPane.read(request, (slug, Article.Brief(literal = false), None)) { shown =>
      articleTag(
        Classes.of(Class.ReadingItem),
        onMountCallback(_ => named(WindowKey.Article(slug), WindowKey.Caption.lift.rewrapped(shown.article.title))),
        h2(LibraryPage.written(shown.article.title)),
        p(
          Classes.of(Class.Muted),
          LibraryPage.written(shown.article.kind),
          " · ",
          LibraryLists.period(from = shown.article.periodStart, to = shown.article.periodEnd)
        ),
        div(
          Classes.of(Class.Toolbar),
          a(
            Classes.of(Class.Btn),
            href := ReadingPane.articlePath(slug),
            target := "_blank",
            rel := "noopener",
            "Open in a new tab"
          ),
          button(Classes.of(Class.Btn), "Pin as window", onClick --> (_ => open(WindowKey.Article(slug))))
        ),
        personal.item(MyLibrary.article(slug), Target.Title.lift.rewrapped(shown.article.title), held),
        personal.actions(WindowKey.Article(slug), Target.Title.lift.rewrapped(shown.article.title), held),
        shown.article.summary.map(summary =>
          div(Classes.of(Class.ReadingText), HtmlSink(Val(NoteMarkup.of(summary))).bound)
        ),
        div(
          Classes.of(Class.ReadingText),
          HtmlSink(
            Val(
              NoteMarkup.of(
                ReadingPane
                  .limit[ReadingPane.Opening](Token.ReadingOpening)
                  .fold(Markdown.lines(Vector(LibraryPage.written(shown.article.body))))(limit =>
                    ReadingPane.Opening.of(shown.article.body, limit)
                  )
              )
            )
          ).bound
        ),
        a(Classes.of(Class.Btn), href := ReadingPane.articlePath(slug), "Read the article"),
        h3(s"Sources cited · ${shown.sourcesCited.size}"),
        ul(
          shown.sourcesCited.map(cited =>
            li(
              button(
                Classes.of(Class.Btn),
                LibraryPage.written(cited.citekey),
                onClick --> (_ => open(WindowKey.Source(cited.citekey)))
              )
            )
          )
        )
      )
    }

  private def citations(citekey: Citekey, held: Entitlements)(using Allowed[Permission.LibraryRead]): HtmlElement =
    val request = Request.of(LibraryOperations, LibraryOperations.Neighbors, transport)
    ReadingPane.read(request, (citekey, List.empty[Edge.Kind])) { neighbors =>
      div(
        h3(s"What it cites · ${neighbors.count(_.direction == Edge.Direction.Out)}"),
        h3(s"Who answers it · ${neighbors.filter(ReadingPane.answering).map(_.citekey).distinct.size}"),
        ul(neighbors.map(neighbor => li(neighbor.kind.toString, " · ", LibraryPage.written(neighbor.citekey)))),
        held.allowed[Permission.ResearchRead].fold(emptyNode) { allowed =>
          given Allowed[Permission.ResearchRead] = allowed
          val articles = Request.of(ArticleOperations, ArticleOperations.SourceArticles, transport)
          ReadingPane.read(articles, citekey)(found =>
            div(h3(s"Cited in articles · ${found.size}"), ul(found.map(row => li(LibraryPage.written(row.title)))))
          )
        }
      )
    }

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
        .fold(Sidebar.refused)(allowed => SourceEditor(shown.source, allowed, transport, () => saved(citekey)).element)
    )

object ReadingPane:
  private def limit[A](token: Token)(using dom: DomValue[A]): Option[A] =
    dom.read(window.getComputedStyle(document.documentElement).getPropertyValue(s"--${token.name}").trim).toOption

  type Opening = Opening.T
  object Opening extends Newtype[Int, Pure]:
    def of(body: Article.Body, limit: Opening): Markdown =
      val text = LibraryPage
        .written(Article.Body.withoutSources(body))
        .linesIterator
        .dropWhile(line => line.trim.isEmpty || line.startsWith("#"))
        .mkString("\n")
      Markdown.lines(Vector(text.take(unwrap(limit))))

  def path(citekey: Citekey): String = s"/source/${Call.component(LibraryPage.written(citekey))}"
  def articlePath(slug: Slug): String = s"/article/${Call.component(LibraryPage.written(slug))}"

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
