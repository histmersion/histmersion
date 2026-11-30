package com.histmersion
package domain.library.sources
import hearth.kindlings.optics.syntax.*

import com.histmersion.api.GeoPoint
import com.histmersion.api.given

import org.yaml.snakeyaml.Yaml
import scala.compiletime.asMatchable
import scala.jdk.CollectionConverters.*
import java.nio.file.{Files, Path}
import com.histmersion.util.data.mirror.Frontmatter
import com.histmersion.api.library.Confidence
import com.histmersion.util.storage.SafePath
import com.histmersion.api.catalogue.Period
import com.histmersion.api.checks.Lint
import com.histmersion.api.library.{Edge, Finding, Source}
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.util.storage.TextFiles
import com.histmersion.api.library.Citekey
import com.histmersion.api.catalogue.Year
import com.histmersion.api.library.Title
import com.histmersion.api.library.AuthorName
import com.histmersion.api.library.Doi
import com.histmersion.api.catalogue.Longitude
import com.histmersion.api.catalogue.Latitude
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.FileSystem, "pending G23 (files only through util.storage)")
@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
object SourceNote:
  type Text = Text.T
  object Text extends Newtype[String, Pure]

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def note(s: Source): Text =
    Text(frontmatterOf(s).note(s.notes.map(n => Frontmatter.NoteBody(n.value.trim)).filter(_.value.nonEmpty)).value)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def frontmatter(s: Source): Frontmatter.Block = frontmatterOf(s).yaml

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def frontmatterOf(s: Source): Frontmatter =
    Frontmatter(
      List(
        field("citekey", s.citekey.value),
        field("doi", s.doi.map(_.value).orNull),
        field("title", s.title.value),
        field("authors", s.authors.map(_.value).asJava),
        field("year", s.year.map(_.value.toInt).map(Int.box).orNull),
        field("venue", s.venue.map(_.value).orNull),
        field("source", s.provenance.orNull),
        field("calibre_id", s.calibreId.orNull),
        field("status", s.status.toString.toLowerCase(java.util.Locale.ROOT)),
        field("superseded_by", s.edges.find(_.kind == Edge.Kind.SupersededBy).map(_.dst.value).orNull),
        field("topics", s.topics.asJava),
        field("regions", s.regions.asJava),
        field("tags", s.tags.asJava),
        field("period_start", s.period.map(p => Long.box(p.start.value)).orNull),
        field("period_end", s.period.map(p => Long.box(p.end.value)).orNull),
        field("cited_by_count", s.citedByCount.map(c => Int.box(c.value)).orNull),
        field("influential_citations", s.influentialCitations.map(c => Int.box(c.value)).orNull),
        field("summary", s.summary.orNull),
        field("findings", s.findings.map(finding).asJava)
      )
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def field(key: String, value: Any): (Frontmatter.Key, Any) = (Frontmatter.Key(key), value)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def finding(f: Finding): java.util.Map[String, Any] =
    val m = new java.util.LinkedHashMap[String, Any]()
    m.put("claim", f.claim)
    m.put("region", f.region.orNull)
    m.put("lat", f.geo.map(g => Double.box(g.lat.value)).orNull)
    m.put("lon", f.geo.map(g => Double.box(g.lon.value)).orNull)
    m.put("period_start", f.period.map(p => Long.box(p.start.value)).orNull)
    m.put("period_end", f.period.map(p => Long.box(p.end.value)).orNull)
    m.put("period_name", f.periodName.orNull)
    m.put("tags", f.tags.asJava)
    m.put("confidence", f.confidence.map(_.toString.toLowerCase(java.util.Locale.ROOT)).orNull)
    m.put("significance", f.significance.orNull)
    m

  def parseFile(p: Path)(using files: TextFiles): Option[Source] = parseFile(p, None)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def parseFile(p: Path, confineTo: Option[SafePath.Base])(using files: TextFiles): Option[Source] =
    val text = Text(files.read(p).value)
    val fallbackCitekey = Citekey(p.getFileName.toString.stripSuffix(".md"))
    parseNote(text, fallbackCitekey).map(src => src.modify(_.ocrMarkdown).setTo(fullText(p, yamlMap(text), confineTo)))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def parseNote(text: Text, fallbackCitekey: Citekey): Option[Source] =
    extractYaml(text).map { y =>
      val m = parse(y)
      val src = toSource(m, fallbackCitekey)
      src
        .modify(_.edges)
        .setTo(edgesOf(src.citekey, m, text))
        .modify(_.notes)
        .setTo(bodyOf(text))
        .modify(_.topics)
        .setTo(withLinkedTopics(src.topics, src.citekey, text))
    }

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  private def yamlMap(text: Text): Map[String, Any] = extractYaml(text).map(parse).getOrElse(Map.empty)

  private val CkLink = """\[\[([a-z][a-z0-9]*_[a-z0-9_]+)(?:\|[^\]]*)?\]\]""".r
  private val RelTag = """^(refutes|challenges|updates|supersedes)_(.+)$""".r

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def linkTargets(citekey: Citekey, noteText: Text): (List[Citekey], List[Source.Topics]) =
    val (cites, topics) = CkLink
      .findAllMatchIn(noteText.value)
      .map(_.group(1))
      .filter(_ != citekey.value)
      .toList
      .distinct
      .partition(t => Lint.looksLikeCitekey(Citekey(t)))
    (cites.map(Citekey(_)), topics.map(Source.Topics(_)))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def edgesOf(citekey: Citekey, m: Map[String, Any], noteText: Text): List[Edge] =
    val superseded = str(m, "superseded_by").map(d => Edge(citekey, Citekey(d), Edge.Kind.SupersededBy)).toList
    val rel = list(m, "topics").flatMap {
      case RelTag(kind, dst) => Edge.Kind.fromWire(Edge.Kind.Wire(kind)).map(k => Edge(citekey, Citekey(dst), k))
      case _                 => None
    }
    val links = linkTargets(citekey, noteText)._1.map(dst => Edge(citekey, dst, Edge.Kind.References))
    (superseded ++ rel ++ links).distinct

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def withLinkedTopics(topics: List[Source.Topics], citekey: Citekey, noteText: Text): List[Source.Topics] =
    val have = topics.map(_.value.toLowerCase(java.util.Locale.ROOT)).toSet
    topics ++ linkTargets(citekey, noteText)._2.filterNot(t => have(t.value.toLowerCase(java.util.Locale.ROOT)))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def fullText(notePath: Path, m: Map[String, Any], confineTo: Option[SafePath.Base])(using
      files: TextFiles
  ): Option[Source.OcrMarkdown] =
    str(m, "md_path").flatMap { rel =>
      Option(notePath.getParent)
        .flatMap(a => Option(a.getParent))
        .flatMap(a => Option(a.getParent))
        .map(_.resolve(rel))
        .filter(SafePath.within(confineTo, _))
        .filter(files.exists(_))
        .map(f => Source.OcrMarkdown(files.read(f).value.filterNot(_.toInt == 0)))
    }

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def extractYaml(text: Text): Option[String] = split(text.value).map(_._1)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def bodyOf(text: Text): Option[Source.Notes] =
    split(text.value).map(_._2).map(_.trim).filter(_.nonEmpty).map(Source.Notes(_))

  private def split(text: String): Option[(String, String)] =
    val t = text.stripPrefix("﻿")
    if !t.startsWith("---") then None
    else
      val rest = t.drop(3)
      val end = rest.indexOf("\n---")
      if end < 0 then None
      else
        val after = rest.substring(end + "\n---".length)
        val body = after.indexOf('\n') match
          case -1 => ""
          case i  => after.substring(i + 1)
        Some((rest.substring(0, end), body))

  private def parse(yaml: String): Map[String, Any] =
    Option(new Yaml().load[AnyRef](yaml)) match
      case Some(m: java.util.Map[?, ?]) => m.asScala.toMap.map((k, v) => k.toString -> v)
      case _                            => Map.empty

  private def raw(m: Map[String, Any], k: String): Option[Matchable] =
    m.get(k).flatMap(v => Option(v)).map(_.asMatchable)
  private def str(m: Map[String, Any], k: String): Option[String] =
    raw(m, k).map(_.toString).filter(s => s.nonEmpty && s != "null")
  private def list(m: Map[String, Any], k: String): List[String] = raw(m, k) match
    case Some(l: java.util.List[?]) => l.asScala.toList.flatMap(x => Option(x)).map(_.toString)
    case _                          => Nil
  private def int(m: Map[String, Any], k: String): Option[Int] = raw(m, k) match
    case Some(n: java.lang.Number) => Some(n.intValue)
    case Some(o)                   => o.toString.toIntOption
    case None                      => None
  private def long(m: Map[String, Any], k: String): Option[Long] = raw(m, k) match
    case Some(n: java.lang.Number) => Some(n.longValue)
    case Some(o)                   => o.toString.toLongOption
    case None                      => None
  private def double(m: Map[String, Any], k: String): Option[Double] = raw(m, k) match
    case Some(n: java.lang.Number) => Some(n.doubleValue)
    case Some(o)                   => o.toString.toDoubleOption
    case None                      => None

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def period(m: Map[String, Any]): Option[Period] =
    (long(m, "period_start"), long(m, "period_end")) match
      case (Some(a), Some(b)) if a <= b => Some(Period(Year(a), Year(b)))
      case (Some(a), Some(b))           => Some(Period(Year(b), Year(a)))
      case _                            => None

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def toSource(m: Map[String, Any], fallbackCitekey: Citekey): Source =
    val citekey = str(m, "citekey").map(Citekey(_)).getOrElse(fallbackCitekey)
    Source(
      citekey = citekey,
      title = Title(str(m, "title").getOrElse(fallbackCitekey.value)),
      authors = (list(m, "authors")).map(AuthorName.apply),
      doi = (str(m, "doi")).map(Doi.apply),
      year = (int(m, "year")).map(Year.apply),
      venue = (str(m, "venue")).map(Source.Venue.apply),
      status = Source.Status.fromString(Source.Status.Wire(str(m, "status").getOrElse("unassessed"))),
      topics = list(m, "topics").map(Source.Topics(_)),
      regions = list(m, "regions").map(Source.Regions(_)),
      tags = list(m, "tags").map(Source.Tags(_)),
      period = period(m),
      summary = str(m, "summary").map(Source.Summary(_)),
      citedByCount = int(m, "cited_by_count").map(Source.CitedByCount(_)),
      influentialCitations = int(m, "influential_citations").map(Source.InfluentialCitations(_)),
      provenance = str(m, "source").map(Source.Provenance(_)),
      calibreId = str(m, "calibre_id").map(Source.CalibreId(_)),
      findings = findings(m, citekey)
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def findings(m: Map[String, Any], citekey: Citekey): List[Finding] =
    raw(m, "findings") match
      case Some(l: java.util.List[?]) =>
        l.asScala.toList.map(_.asMatchable).zipWithIndex.collect { case (fm: java.util.Map[?, ?], i) =>
          val f = fm.asScala.toMap.map((k, v) => k.toString -> v)
          val geo = (double(f, "lon"), double(f, "lat")) match
            case (Some(x), Some(y)) => Some(GeoPoint(Longitude(x), Latitude(y)))
            case _                  => None
          Finding(
            id = Finding.Id(s"${citekey.value}#$i"),
            citekey = citekey,
            claim = Finding.Claim(str(f, "claim").getOrElse("")),
            region = str(f, "region").map(Finding.Region(_)),
            geo = geo,
            period = period(f),
            periodName = str(f, "period_name").map(Finding.PeriodName(_)),
            tags = list(f, "tags").map(Finding.Tags(_)),
            confidence = str(f, "confidence").flatMap(c => Confidence.fromString(Confidence.Wire(c))),
            significance = str(f, "significance").map(Finding.Significance(_))
          )
        }
      case _ => Nil
