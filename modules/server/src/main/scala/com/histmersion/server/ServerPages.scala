package com.histmersion.server

import com.histmersion.api.kernel.{BuildId, Html}
import com.histmersion.api.kernel.Html.html
import com.histmersion.api.kernel.style.Class
import com.histmersion.api.library.Citekey
import com.histmersion.domain.kernel.problem.{Outcome, Problems}
import com.histmersion.domain.library.page.{SourcePage, SourcePages}
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.operations.grant.{Authorizer, Grant}
import com.histmersion.operations.registry.Answers
import sttp.model.{Header, HeaderNames, StatusCode}
import sttp.shared.Identity
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.{endpoint, extractFromRequest, header, htmlBodyUtf8, path, query, statusCode, stringToPath}

final class ServerPages(
    sources: SourcePages,
    authentication: ServerAuthentication,
    authorizer: Authorizer,
    answers: ServerAnswers,
    build: BuildId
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
      .out(htmlBodyUtf8)
      .serverLogicSuccess[Identity] { (citekey, whole, fragment, asked, request) =>
        val full = if whole then SourcePage.Full.Full else SourcePage.Full.SummaryOnly
        val shell = if fragment then SourcePage.Shell.Fragment else SourcePage.Shell.Page
        val answer = authentication
          .principal(request)
          .flatMap(principal =>
            authorizer.lend(Grant.LibraryRead, principal)(sources.page(citekey, full, asked)).flatten
          )
        answer match
          case Right(SourcePages.Answer.Shown(title, body)) =>
            (StatusCode.Ok, None, ServerPages.framed(title.shown, body, shell, build).markup)
          case Right(SourcePages.Answer.Moved(current)) =>
            val to = SourcePage.Address.of(current, full, shell, asked).shown
            (
              StatusCode.MovedPermanently,
              Some(to),
              html"""<p>Moved to <a href="$to">${current.shown}</a>.</p>""".markup
            )
          case Left(problems) => ServerPages.refused(citekey, problems, shell, answers, build)
      }

object ServerPages:
  def framed(title: String, body: Html, shell: SourcePage.Shell, build: BuildId): Html = shell match
    case SourcePage.Shell.Fragment => body
    case SourcePage.Shell.Page     =>
      Html.joined(
        Vector(
          html"""<!doctype html><html lang="en"><head><meta charset="utf-8">""",
          html"""<meta name="viewport" content="width=device-width,initial-scale=1"><title>$title · Histmersion</title>""",
          html"""<link rel="stylesheet" href="/web/style.css?v=${BuildId.written(build)}"></head>""" ++
            html"""<body${Html.classes(Class.ArticlePage)} data-page="source">""",
          html"""<div${Html.classes(Class.Nav)}><a href="/">← Histmersion</a></div>""",
          html"""<main id="page-content">$body</main>""",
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
      build: BuildId
  ): (StatusCode, Option[String], String) =
    Answers.outcome(problems) match
      case Outcome.NotFound | Outcome.Usage =>
        val body = html"<p>No source <code>${citekey.shown}</code>.</p>"
        (StatusCode.NotFound, None, framed("Not found", body, shell, build).markup)
      case Outcome.Refused | Outcome.Conflict | Outcome.Fault | Outcome.Unreachable | Outcome.Unavailable |
          Outcome.Unknown =>
        val (status, error) = answers.error(problems)
        val body = html"<p>${error.problems.head.text.shown}</p>"
        (status, None, framed("Not shown", body, shell, build).markup)
