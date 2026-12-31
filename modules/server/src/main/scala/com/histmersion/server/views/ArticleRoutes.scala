package com.histmersion
package server.views

import api.kernel.BuildId
import api.kernel.Html.html
import api.research.articles.Slug
import domain.kernel.problem.Outcome
import domain.library.page.SourcePage
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import operations.registry.Answers
import server.{PageTheme, ServerAnswers, ServerAuthentication, ServerPages, WebPage}
import util.runtime.Live

import sttp.model.{Header, HeaderNames, StatusCode}
import sttp.shared.Identity
import sttp.tapir.{endpoint, extractFromRequest, header, headers, htmlBodyUtf8, path, query, statusCode, stringToPath}
import sttp.tapir.server.ServerEndpoint

final class ArticleRoutes(
    pages: ArticlePages,
    authentication: ServerAuthentication,
    authorizer: Authorizer,
    answers: ServerAnswers,
    build: BuildId,
    theme: Live[PageTheme]
):
  def endpoints: List[ServerEndpoint[Any, Identity]] = List(page, redirect)

  private def page: ServerEndpoint[Any, Identity] =
    endpoint.get
      .in("article" / path[Slug]("slug"))
      .in(query[Boolean]("fragment").default(false))
      .in(query[Option[SourcePage.Query]]("q"))
      .in(extractFromRequest(request => request))
      .out(statusCode)
      .out(header(Header(WebPage.policyHeader, WebPage.policy)))
      .out(header(Header(HeaderNames.CacheControl, "no-store")))
      .out(headers)
      .out(htmlBodyUtf8)
      .serverLogicSuccess[Identity] { (slug, fragment, query, request) =>
        val shell = if fragment then SourcePage.Shell.Fragment else SourcePage.Shell.Page
        val opened = ServerPages.Opened.of(authentication, request, shell)
        val frame = ServerPages.Frame(build, opened.session, theme.current)
        val answer = authentication
          .principal(request)
          .flatMap(principal => authorizer.lend(Grant.ResearchRead, principal)(pages.page(slug, query)).flatten)
        answer match
          case Right(shown) =>
            (
              StatusCode.Ok,
              opened.cookies,
              ServerPages.framed(shown.title.shown, shown.body, shell, frame, ServerPages.Kind.Article).markup
            )
          case Left(problems) =>
            val (status, title, body) = Answers.outcome(problems) match
              case Outcome.NotFound | Outcome.Usage =>
                (StatusCode.NotFound, "Not found", html"<p>No article <code>${slug.shown}</code>.</p>")
              case Outcome.Refused | Outcome.Conflict | Outcome.Fault | Outcome.Unreachable | Outcome.Unavailable |
                  Outcome.Unknown =>
                val (status, error) = answers.error(problems)
                (status, "Not shown", html"<p>${error.problems.head.text.shown}</p>")
            (status, opened.cookies, ServerPages.framed(title, body, shell, frame, ServerPages.Kind.Article).markup)
      }

  private def redirect: ServerEndpoint[Any, Identity] =
    endpoint.get
      .in("articles")
      .out(statusCode(StatusCode.Found))
      .out(header[String](HeaderNames.Location))
      .serverLogicSuccess[Identity](_ => "/article/index")
