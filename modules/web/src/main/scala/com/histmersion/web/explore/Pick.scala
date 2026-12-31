package com.histmersion
package web.explore

import api.kernel.time.Year
import api.library.Citekey
import kernel.boundary.dom.DomValue

final case class Pick(title: String, members: Vector[MapPoints]) derives CanEqual:
  def sources: Vector[Pick.Source] = Pick.sources(members)

  def others: Vector[MapPoints] = members.filter(_.kind != PointLayers.Kind.Findings)

object Pick:
  final case class Source(citekey: Citekey, title: String, findings: Vector[MapPoints]) derives CanEqual:
    def meta: String =
      val dates = Year.span(
        start = findings.flatMap(_.properties.field("periodStart").asNumber).minOption.map(Regions.Signed.year),
        end = findings.flatMap(_.properties.field("periodEnd").asNumber).maxOption.map(Regions.Signed.year)
      )
      Vector(Pick.counted(findings.size, "finding"), dates).filter(_.nonEmpty).mkString(" · ")

    def claim(most: Int): String =
      findings.headOption.flatMap(_.properties.field("claim").asText).fold("")(text => Pick.clipped(text, most))

  private def citekey(point: MapPoints): Option[Citekey] =
    point.properties.field("citekey").asText.flatMap(text => summon[DomValue[Citekey]].read(text).toOption)

  private def written(citekey: Citekey): String = summon[DomValue[Citekey]].write(citekey)

  def sources(members: Vector[MapPoints]): Vector[Source] =
    val findings = members.filter(_.kind == PointLayers.Kind.Findings)
    findings
      .flatMap(citekey)
      .distinct
      .map { cited =>
        val held = findings.filter(point => citekey(point).contains(cited)).sortBy(_.key.text)
        Source(cited, held.headOption.fold("")(_.title), held)
      }
      .sortBy(source => (-source.findings.size, written(source.citekey)))

  def counted(count: Long, word: String): String = if count == 1 then s"1 $word" else s"$count ${word}s"

  def summary(members: Vector[MapPoints]): String =
    PointLayers.Kind.values.toVector
      .map(kind => kind -> MapPoints.Count.of(members.filter(_.kind == kind)).number)
      .filter(_._2 > 0)
      .map((kind, count) => counted(count, Pick.noun(kind)))
      .mkString(", ")

  def noun(kind: PointLayers.Kind): String = kind match
    case PointLayers.Kind.Findings => "finding"
    case PointLayers.Kind.Sites    => "site"
    case PointLayers.Kind.Events   => "event"
    case PointLayers.Kind.Pictures => "picture"

  def listable(members: Vector[MapPoints], most: Int): Boolean =
    members.forall(_.weight == 1) && members.size <= most

  def clipped(text: String, most: Int): String =
    val flat = text.replaceAll("\\s+", " ").trim
    if flat.length <= most then flat else flat.take(most).trim + "…"
