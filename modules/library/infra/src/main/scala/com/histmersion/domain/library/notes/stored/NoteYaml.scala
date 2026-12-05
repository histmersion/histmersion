package com.histmersion.domain.library.notes.stored

import com.histmersion.domain.library.findings.Finding
import com.histmersion.domain.library.notes.SourceNote
import com.histmersion.domain.library.sources.Source
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.yaml.Yaml.{Field, Key, Mapping}
import io.github.iltotore.iron.constraint.any.Pure

final class NoteYaml extends SourceNote.Format:
  import NoteYaml.*

  def written(note: SourceNote): SourceNote.Text =
    val source = note.source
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
        Field.of(Key("superseded_by"), note.supersededBy),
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

object NoteYaml:
  type Word = Word.T
  object Word extends Newtype[String, Pure]

  private def mapping(finding: Finding): Mapping =
    Mapping(
      Vector(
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
