package com.histmersion
package api.library.search

import api.kernel.time.Year
import api.library.Citekey
import api.library.findings.Finding
import api.library.sources.Source
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

object Search:
  type Verbose = Verbose.T
  object Verbose extends Newtype[Boolean, Pure]:
    private[search] def detailed(asked: Option[Verbose]): Boolean = asked.forall(unwrap)

  final case class Asked(
      q: Option[Words],
      tag: List[Tag],
      author: List[Author],
      place: List[Place],
      topic: List[Topic],
      status: List[Status],
      yearFrom: Option[Year],
      yearTo: Option[Year],
      from: Option[Year],
      to: Option[Year],
      minLon: Option[Finding.Degrees],
      minLat: Option[Finding.Degrees],
      maxLon: Option[Finding.Degrees],
      maxLat: Option[Finding.Degrees],
      sort: Option[Sort],
      limit: Option[Count],
      offset: Option[Count],
      title: Option[TitlePart],
      goal: Option[Goal]
  )

  final case class Found(total: Count, hits: Vector[Hit], offset: Count, next: Option[Count])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Found:
    def of(total: Count, hits: Vector[Hit], offset: Count): Found =
      val onward = offset.number + hits.size
      Found(
        total = total,
        hits = hits,
        offset = offset,
        next = Option.when(hits.nonEmpty && onward < total.number)(Count.counted(onward))
      )

  final case class Hit(source: Listed, matched: Vector[Match], why: Vector[Reason])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Listed(
      citekey: Citekey,
      title: Source.Title,
      year: Option[Year],
      status: Source.Status,
      topics: Vector[Source.Topic],
      regions: Vector[Source.Region],
      periodStart: Option[Year],
      periodEnd: Option[Year],
      summary: Option[Source.Summary],
      snippet: Option[Snippet],
      matchedHeading: Option[Heading],
      doi: Option[Source.Doi],
      authors: Vector[Source.Author]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Match(
      id: Match.Id,
      claim: Finding.Claim,
      regionName: Option[Finding.Region],
      lon: Option[Finding.Degrees],
      lat: Option[Finding.Degrees],
      periodStart: Option[Year],
      periodEnd: Option[Year],
      periodName: Option[Finding.PeriodName],
      tags: Vector[Finding.Tag],
      why: Vector[Reason],
      places: Vector[Match.Place]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Match:
    type Id = Id.T
    object Id extends Newtype[String, Pure]

    type Place = Place.T
    object Place extends Newtype[String, Pure]

  type Words = Words.T
  object Words extends Newtype[String, Pure]

  type Goal = Goal.T
  object Goal extends Newtype[String, Pure]

  type Tag = Tag.T
  object Tag extends Newtype[String, Pure]

  type Author = Author.T
  object Author extends Newtype[String, Pure]

  type Place = Place.T
  object Place extends Newtype[String, Pure]

  type Topic = Topic.T
  object Topic extends Newtype[String, Pure]

  type Status = Status.T
  object Status extends Newtype[String, Pure]

  type Sort = Sort.T
  object Sort extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    extension (count: Count) private[search] def number: Int = unwrap(count)
    private[search] def counted(number: Int): Count = carry(number)

  type TitlePart = TitlePart.T
  object TitlePart extends Newtype[String, Pure]

  type Snippet = Snippet.T
  object Snippet extends Newtype[String, Pure]

  type Heading = Heading.T
  object Heading extends Newtype[String, Pure]

  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]:
    def titleMatches(words: Words): Reason = carry(s"title matches '${words.shown}'")
    def summaryMatches(words: Words): Reason = carry(s"summary matches '${words.shown}'")
    def textMatches(words: Words): Reason = carry(s"full text matches '${words.shown}'")
    def tagged(tag: Tag): Reason = carry(s"tag: ${tag.shown}")
    def authored(author: Source.Author): Reason = carry(s"author: ${author.shown}")
    def inRegion(region: Source.Region): Reason = carry(s"region: ${region.shown}")
    def onTopic(topic: Topic): Reason = carry(s"topic: ${topic.shown}")
    def hasStatus(status: Source.Status): Reason =
      carry(s"status: ${writeToString(status).stripPrefix("\"").stripSuffix("\"")}")
    def published(year: Year): Reason = carry(s"year: ${year.shown}")
    def inPeriod(start: Year, end: Year): Reason = carry(s"period: ${Year.span(start = Some(start), end = Some(end))}")
    def inSpan: Reason = carry("period")
    def inBox: Reason = carry("bbox")
    def atPlace(label: Match.Place): Reason = carry(s"place: ${label.shown}")
