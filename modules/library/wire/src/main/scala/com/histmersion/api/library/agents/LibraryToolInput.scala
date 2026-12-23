package com.histmersion
package api.library.agents

import api.kernel.time.Year
import api.library.Citekey
import api.library.acquisition.Discovered
import api.library.agents.Schemas.omittableCollection
import api.library.query.Query as WireQuery
import api.library.search.{Facet, Search as WireSearch}
import api.library.sources.{Passages as WirePassages, View}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.OmitNone.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.{customise, description, encodedName, format}

object LibraryToolInput:
  type Section = Section.T
  object Section extends Newtype[String, Pure]

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]

  @encodedName("AgentGetSourceInput")
  final case class GetSource(
      citekey: Citekey,
      @description("summary|findings|notes|toc|body|all (default: summary+findings+notes)")
      section: Option[Section],
      @description("Only the body under this heading (prefix match)")
      heading: Option[View.Heading],
      @description("Body slice start (a character offset, e.g. from passages)")
      offset: Option[View.Offset],
      @description("Body slice length")
      chars: Option[View.Length]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Passages(
      @description("The source's citekey (an old, renamed one works too)")
      citekey: Citekey,
      @description("The text to find, matched literally (case- and accent-insensitive); a regex when regex=true")
      query: WirePassages.Query,
      @description("Treat query as a Java regular expression (default false)")
      regex: Option[WirePassages.Regex],
      @description("Passages to show (default 10, max 50)")
      limit: Option[WirePassages.Count],
      @description("Characters of context around each match (default 600, max 3000)")
      context: Option[WirePassages.Units]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("AgentSearchInput")
  final case class Search(
      @description("Free text: words AND-ed, \"a phrase\", -word, or")
      query: Option[WireSearch.Words],
      @description("Every one required")
      @customise(omittableCollection[WireSearch.Topic])
      topics: Option[Vector[WireSearch.Topic]],
      @description("Every one required")
      @customise(omittableCollection[WireSearch.Tag])
      tags: Option[Vector[WireSearch.Tag]],
      @description("Any one, a substring of an author's name")
      @customise(omittableCollection[WireSearch.Author])
      authors: Option[Vector[WireSearch.Author]],
      @description("Any of foundational|current|contested|superseded|debunked|retracted|unassessed")
      @customise(omittableCollection[WireSearch.Status])
      status: Option[Vector[WireSearch.Status]],
      @description("Period start, a signed year (BCE negative)")
      from: Option[Year],
      @description("Period end, a signed year")
      to: Option[Year],
      @description("relevance|cited|period|year|oldest|title")
      sort: Option[WireSearch.Sort],
      @description("Results per page")
      limit: Option[WireSearch.Count],
      @description("The next page's offset, from the listing's footer")
      offset: Option[WireSearch.Count]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("AgentFacetsInput")
  final case class Facets(
      @description("tags|authors|places|topics|status")
      field: Facet.Field,
      @description("Only values starting with this")
      prefix: Option[Facet.Prefix]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Neighbors(
      @description("The source's citekey")
      citekey: Citekey,
      @description("Filter to these edge kinds only: references|challenges|refutes|updates|superseded_by")
      kinds: Option[Vector[Kind]]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Query(
      @description("One read-only SQL statement (Postgres refuses writes)")
      sql: WireQuery.Sql
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Followups(
      @description("A citekey, DOI or arxiv:<id>")
      id: Discovered.Text,
      @description("Only papers published from this year on")
      @format("int32")
      since: Option[Year],
      @description("At most this many citing papers")
      limit: Option[Discovered.Limit]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
