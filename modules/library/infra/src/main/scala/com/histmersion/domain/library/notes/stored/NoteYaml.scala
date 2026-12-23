package com.histmersion
package domain.library.notes.stored

import domain.library.citations.Edge
import domain.library.citations.stored.KindWord
import domain.library.findings.Finding
import domain.library.notes.SourceNote
import domain.library.sources.Source
import kernel.Newtype
import kernel.boundary.yaml.Document
import kernel.boundary.yaml.Yaml.{Field, Key, Mapping}

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

final class NoteYaml extends SourceNote.Format:
  import NoteYaml.*

  def written(note: SourceNote): SourceNote.Text =
    val expressible = rendered(note, Vector.empty)
    val unexpressed = note.unexpressed(expressible)
    if unexpressed.isEmpty then expressible else rendered(note, unexpressed)

  private def rendered(note: SourceNote, relations: Vector[Edge.Outgoing]): SourceNote.Text =
    val source = note.source
    val related = Option.when(relations.nonEmpty)(Field.of(Key("relations"), relations.map(relation))).toVector
    Mapping(
      Vector(
        Field.of(Key("citekey"), source.citekey),
        Field.of(Key("doi"), source.doi),
        Field.of(Key("title"), source.title),
        Field.of(Key("authors"), source.authors),
        Field.of(Key("year"), source.year),
        Field.of(Key("venue"), source.venue),
        Field.of(Key("source"), source.provenance),
        Field.of(Key("calibre_id"), source.calibre),
        Field.of(Key("status"), word(source.status)),
        Field.of(Key("superseded_by"), note.supersededBy)
      ) ++ related ++ Vector(
        Field.of(Key("topics"), source.topics),
        Field.of(Key("regions"), source.regions),
        Field.of(Key("tags"), source.tags),
        Field.of(Key("period_start"), source.period.map(_.start)),
        Field.of(Key("period_end"), source.period.map(_.end)),
        Field.of(Key("cited_by_count"), source.citedBy),
        Field.of(Key("influential_citations"), source.influential),
        Field.of(Key("summary"), source.summary),
        Field.of(Key("findings"), note.findings.map(mapping))
      )
    ).note[SourceNote.Text, Source.Notes, Pure](note.body)

  def read(text: SourceNote.Text): Option[SourceNote.Read] =
    Document.note[SourceNote.Text, Source.Notes](text).map { note =>
      val front = note.front
      SourceNote.Read(
        citekey = front.get[SourceNote.Read.Name](Key("citekey")),
        title = front.get[Source.Title](Key("title")),
        authors = front.get[Vector[Source.Author]](Key("authors")).getOrElse(Vector.empty),
        doi = front.get[Source.Doi](Key("doi")),
        year = front.get[SourceNote.Read.Number](Key("year")),
        venue = front.get[Source.Venue](Key("venue")),
        provenance = front.get[Source.Provenance](Key("source")),
        calibre = front.get[Source.CalibreId](Key("calibre_id")),
        status = front.get[Word](Key("status")).flatMap(status),
        supersededBy = front.get[Edge.Name](Key("superseded_by")),
        relations = front.documents(Key("relations")).map(related),
        topics = front.get[Vector[Source.Topic]](Key("topics")).getOrElse(Vector.empty),
        regions = front.get[Vector[Source.Region]](Key("regions")).getOrElse(Vector.empty),
        tags = front.get[Vector[Source.Tag]](Key("tags")).getOrElse(Vector.empty),
        period = span(front),
        citedBy = front.get[Source.Count](Key("cited_by_count")),
        influential = front.get[Source.Count](Key("influential_citations")),
        summary = front.get[Source.Summary](Key("summary")),
        findings = front.documents(Key("findings")).map(noted),
        body = note.body
      )
    }

object NoteYaml:
  type Word = Word.T
  object Word extends Newtype[String, Pure]:
    extension (word: Word) def folded: Word = carry(unwrap(word).toLowerCase(Locale.ROOT))

  private def span(front: Document): SourceNote.Read.Span =
    SourceNote.Read.Span(
      start = front.get[SourceNote.Read.Number](Key("period_start")),
      end = front.get[SourceNote.Read.Number](Key("period_end"))
    )

  private def noted(front: Document): SourceNote.Read.Noted =
    SourceNote.Read.Noted(
      id = front.get[Finding.Id](Key("id")),
      claim = front.get[Finding.Claim](Key("claim")),
      region = front.get[Finding.Region](Key("region")),
      latitude = front.get[SourceNote.Read.Degrees](Key("lat")),
      longitude = front.get[SourceNote.Read.Degrees](Key("lon")),
      period = span(front),
      periodName = front.get[Finding.PeriodName](Key("period_name")),
      tags = front.get[Vector[Finding.Tag]](Key("tags")).getOrElse(Vector.empty),
      confidence = front.get[Word](Key("confidence")).flatMap(confidence),
      significance = front.get[Word](Key("significance")).flatMap(significance)
    )

  private def relation(edge: Edge.Outgoing): Mapping =
    Mapping(Vector(Field.of(Key("kind"), KindWord.of(edge.kind)), Field.of(Key("to"), edge.to)))

  private def related(front: Document): SourceNote.Read.Related =
    SourceNote.Read.Related(
      kind = front.get[Word](Key("kind")).flatMap(word => KindWord.lift.carried(word.folded).kind),
      to = front.get[Edge.Name](Key("to"))
    )

  private def status(read: Word): Option[Source.Status] =
    Source.Status.values.find(known => word(known) == read.folded)

  private def confidence(read: Word): Option[Finding.Confidence] =
    Finding.Confidence.values.find(known => word(known) == read.folded)

  private def significance(read: Word): Option[Finding.Significance] =
    Finding.Significance.values.find(known => word(known) == read.folded)

  private def mapping(finding: Finding): Mapping =
    Mapping(
      Vector(
        Field.of(Key("id"), finding.id),
        Field.of(Key("claim"), finding.claim),
        Field.of(Key("region"), finding.region),
        Field.of(Key("lat"), finding.point.map(_.latitude)),
        Field.of(Key("lon"), finding.point.map(_.longitude)),
        Field.of(Key("period_start"), finding.period.map(_.start)),
        Field.of(Key("period_end"), finding.period.map(_.end)),
        Field.of(Key("period_name"), finding.periodName),
        Field.of(Key("tags"), finding.tags),
        Field.of(Key("confidence"), finding.confidence.map(word)),
        Field.of(Key("significance"), finding.significance.map(word))
      )
    )

  def word(status: Source.Status): Word = status match
    case Source.Status.Foundational => Word("foundational")
    case Source.Status.Current      => Word("current")
    case Source.Status.Contested    => Word("contested")
    case Source.Status.Superseded   => Word("superseded")
    case Source.Status.Debunked     => Word("debunked")
    case Source.Status.Retracted    => Word("retracted")
    case Source.Status.Unassessed   => Word("unassessed")

  def word(confidence: Finding.Confidence): Word = confidence match
    case Finding.Confidence.High      => Word("high")
    case Finding.Confidence.Medium    => Word("medium")
    case Finding.Confidence.Low       => Word("low")
    case Finding.Confidence.Contested => Word("contested")

  def word(significance: Finding.Significance): Word = significance match
    case Finding.Significance.Mention      => Word("mention")
    case Finding.Significance.Discussion   => Word("discussion")
    case Finding.Significance.Analysis     => Word("analysis")
    case Finding.Significance.PrimaryTopic => Word("primary_topic")
