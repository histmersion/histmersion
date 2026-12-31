package com.histmersion
package server

import api.kernel.{BuildId, Html, SessionToken}
import api.kernel.Html.html
import api.kernel.style.Class
import api.library.Citekey
import domain.kernel.problem.{Outcome, Problems}
import domain.library.page.{SourcePage, SourcePages}
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import operations.registry.Answers
import util.runtime.Live

import sttp.model.{Header, HeaderNames, StatusCode}
import sttp.shared.Identity
import sttp.tapir.{endpoint, extractFromRequest, header, headers, htmlBodyUtf8, path, query, statusCode, stringToPath}
import sttp.tapir.model.ServerRequest
import sttp.tapir.server.ServerEndpoint

final class ServerPages(
    sources: SourcePages,
    authentication: ServerAuthentication,
    authorizer: Authorizer,
    answers: ServerAnswers,
    build: BuildId,
    theme: Live[PageTheme]
):
  def endpoints: List[ServerEndpoint[Any, Identity]] = List(source)

  private def source: ServerEndpoint[Any, Identity] =
    endpoint.get
      .in("source" / path[Citekey]("citekey"))
      .in(query[Boolean]("full").default(false))
      .in(query[Boolean]("fragment").default(false))
      .in(query[Option[SourcePage.Query]]("q"))
      .in(extractFromRequest(request => request))
      .out(statusCode)
      .out(header[Option[String]](HeaderNames.Location))
      .out(header(Header(WebPage.policyHeader, WebPage.policy)))
      .out(header(Header(HeaderNames.CacheControl, "no-store")))
      .out(headers)
      .out(htmlBodyUtf8)
      .serverLogicSuccess[Identity] { (citekey, whole, fragment, asked, request) =>
        val full = if whole then SourcePage.Full.Full else SourcePage.Full.SummaryOnly
        val shell = if fragment then SourcePage.Shell.Fragment else SourcePage.Shell.Page
        val opened = ServerPages.Opened.of(authentication, request, shell)
        val frame = ServerPages.Frame(build, opened.session, theme.current)
        val answer = authentication
          .principal(request)
          .flatMap(principal =>
            authorizer.lend(Grant.LibraryRead, principal)(sources.page(citekey, full, asked)).flatten
          )
        answer match
          case Right(SourcePages.Answer.Shown(title, body)) =>
            (StatusCode.Ok, None, opened.cookies, ServerPages.framed(title.shown, body, shell, frame).markup)
          case Right(SourcePages.Answer.Moved(current)) =>
            val to = SourcePage.Address.of(current, full, shell, asked).shown
            (
              StatusCode.MovedPermanently,
              Some(to),
              Nil,
              html"""<p>Moved to <a href="$to">${current.shown}</a>.</p>""".markup
            )
          case Left(problems) =>
            val (status, page) = ServerPages.refused(citekey, problems, shell, answers, frame)
            (status, None, opened.cookies, page)
      }

object ServerPages:
  enum Kind(val word: String) derives CanEqual:
    case Source extends Kind("source")
    case Article extends Kind("article")

  final case class Frame(build: BuildId, session: Option[SessionToken], theme: PageTheme)

  final case class Opened(cookies: List[Header], session: Option[SessionToken])

  object Opened:
    def of(authentication: ServerAuthentication, request: ServerRequest, shell: SourcePage.Shell): Opened =
      shell match
        case SourcePage.Shell.Fragment => Opened(Nil, None)
        case SourcePage.Shell.Page     =>
          authentication.opening(request) match
            case ServerAuthentication.Opening.Issued(opened) =>
              Opened(List(Header(HeaderNames.SetCookie, opened.setCookie)), Some(opened.issued.token))
            case ServerAuthentication.Opening.Resumed(token) => Opened(Nil, Some(token))
            case ServerAuthentication.Opening.Closed         => Opened(Nil, None)

  def framed(title: String, body: Html, shell: SourcePage.Shell, frame: Frame, kind: Kind = Kind.Source): Html =
    shell match
      case SourcePage.Shell.Fragment => body
      case SourcePage.Shell.Page     =>
        val version = BuildId.written(frame.build)
        val session = frame.session.fold(Html.empty)(token =>
          html"""<meta name="${SessionToken.meta}" content="${SessionToken.written(token)}">"""
        )
        Html.joined(
          Vector(
            html"""<!doctype html><html lang="en" data-theme="${frame.theme.word}"><head><meta charset="utf-8">""",
            html"""<meta name="viewport" content="width=device-width,initial-scale=1"><title>$title · Histmersion</title>""",
            session ++ html"""<link rel="stylesheet" href="/web/style.css?v=$version"></head>""" ++
              html"""<body${Html.classes(Class.ArticlePage)} data-page="${kind.word}">""",
            html"""<div${Html.classes(Class.Nav)}><a href="/">← Histmersion</a></div>""",
            html"""<main id="page-content">$body</main>""",
            html"""<script src="/web/main.js?v=$version"></script>""",
            html"""</body></html>"""
          ),
          lineBreak
        )

  private def lineBreak: Html = html"""
"""

  private def refused(
      citekey: Citekey,
      problems: Problems,
      shell: SourcePage.Shell,
      answers: ServerAnswers,
      frame: Frame
  ): (StatusCode, String) =
    Answers.outcome(problems) match
      case Outcome.NotFound | Outcome.Usage =>
        val body = html"<p>No source <code>${citekey.shown}</code>.</p>"
        (StatusCode.NotFound, framed("Not found", body, shell, frame).markup)
      case Outcome.Refused | Outcome.Conflict | Outcome.Fault | Outcome.Unreachable | Outcome.Unavailable |
          Outcome.Unknown =>
        val (status, error) = answers.error(problems)
        val body = html"<p>${error.problems.head.text.shown}</p>"
        (status, framed("Not shown", body, shell, frame).markup)
