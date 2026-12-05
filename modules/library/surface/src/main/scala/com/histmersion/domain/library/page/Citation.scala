package com.histmersion.domain.library.page

import com.histmersion.api.kernel.Html
import com.histmersion.api.kernel.Html.html
import com.histmersion.api.kernel.style.Class
import com.histmersion.api.library.citations.Edge as WireEdge
import com.histmersion.api.library.sources.Source as WireSource
import com.histmersion.domain.library.sources.Source
import com.histmersion.kernel.boundary.text.Show.shown

enum Citation derives CanEqual:
  case ToSource(source: WireSource.Detail, kind: WireEdge.Kind)
  case ToArticle(slug: Linked.Slug, title: Linked.Title, kind: Option[WireEdge.Kind])
  case Unresolved(name: WireEdge.Name, kind: WireEdge.Kind)

object Citation:
  extension (citation: Citation)
    def item(resolver: Source.Doi.Resolver): Html = citation match
      case ToSource(source, kind) =>
        html"""<li>${label(word(kind))}${SourcePage.sourceLink(source, SourcePage.readable(source))} """ ++
          html"""<i>${source.title.shown}</i> ${SourcePage.status(source.status)} """ ++
          html"""<span${Html.classes(Class.Ident)}>${SourcePage.identifier(source, resolver)}</span></li>"""
      case ToArticle(slug, title, kind) =>
        html"""<li>${label(kind.fold("article")(word))}""" ++
          html"""${SourcePage.articleLink(slug, SourcePage.Label.of(title.shown))}</li>"""
      case Unresolved(name, kind) =>
        html"""<li>${label(word(kind))}${SourcePage.dangling(SourcePage.Label.of(name.shown))} """ ++
          html"""<span${Html.classes(Class.Muted)}>not in the corpus yet</span></li>"""

  def both(cites: Vector[Citation], citedBy: Vector[Citation], resolver: Source.Doi.Resolver): Html =
    block(anchor = "cites", title = "Cites", listed = cites, resolver = resolver) ++
      block(anchor = "cited-by", title = "Cited by", listed = citedBy, resolver = resolver)

  private def block(anchor: String, title: String, listed: Vector[Citation], resolver: Source.Doi.Resolver): Html =
    if listed.isEmpty then Html.empty
    else
      html"""<h2 id="$anchor">$title (${listed.size.toString})</h2>""" ++
        html"""<ul${Html.classes(Class.Citations)}>${Html.joined(listed.map(_.item(resolver)), Html.empty)}</ul>"""

  private def label(kind: String): Html =
    html"""<span${Html.classes(Class.EdgeKind)}>${SourcePage.displayed(kind)}</span> """

  private def word(kind: WireEdge.Kind): String = kind match
    case WireEdge.Kind.References      => "references"
    case WireEdge.Kind.Challenges      => "challenges"
    case WireEdge.Kind.Refutes         => "refutes"
    case WireEdge.Kind.Updates         => "updates"
    case WireEdge.Kind.SupersededBy    => "superseded_by"
    case WireEdge.Kind.Supersedes      => "supersedes"
    case WireEdge.Kind.Confirms        => "confirms"
    case WireEdge.Kind.Cites           => "cites"
    case WireEdge.Kind.FoundationalFor => "foundational_for"
    case WireEdge.Kind.CompilationOf   => "compilation_of"
    case WireEdge.Kind.ReviewOf        => "review_of"
    case WireEdge.Kind.Verifies        => "verifies"
