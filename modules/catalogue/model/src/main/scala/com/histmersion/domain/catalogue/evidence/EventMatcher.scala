package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.{Event, EventTaxonomy}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

import scala.math.round

object EventMatcher:
  final case class Weights(
      km: Weights.Km,
      years: Weights.Years,
      name: Weights.Name,
      finding: Weights.Finding,
      minScore: Weights.MinScore,
      minNameChars: Weights.MinNameChars,
      maxCandidates: Weights.MaxCandidates,
      sourcesPerName: Weights.SourcesPerName,
      nearFindingsLimit: Weights.NearFindingsLimit
  )

  object Weights:
    type Km = Km.T
    object Km extends Newtype[Double, Pure]:
      private[catalogue] def lifted(raw: Double): Km = carry(raw)
      private[catalogue] def rawOf(value: Km): Double = unwrap(value)

    type Years = Years.T
    object Years extends Newtype[Long, Pure]:
      private[catalogue] def lifted(raw: Long): Years = carry(raw)
      private[catalogue] def rawOf(value: Years): Long = unwrap(value)

    type Name = Name.T
    object Name extends Newtype[Double, Pure]:
      private[catalogue] def lifted(raw: Double): Name = carry(raw)
      private[catalogue] def rawOf(value: Name): Double = unwrap(value)

    type Finding = Finding.T
    object Finding extends Newtype[Double, Pure]:
      private[catalogue] def lifted(raw: Double): Finding = carry(raw)
      private[catalogue] def rawOf(value: Finding): Double = unwrap(value)

    type MinScore = MinScore.T
    object MinScore extends Newtype[Double, Pure]:
      private[catalogue] def lifted(raw: Double): MinScore = carry(raw)
      private[catalogue] def rawOf(value: MinScore): Double = unwrap(value)

    type MinNameChars = MinNameChars.T
    object MinNameChars extends Newtype[Int, Pure]:
      private[catalogue] def lifted(raw: Int): MinNameChars = carry(raw)
      private[catalogue] def rawOf(value: MinNameChars): Int = unwrap(value)

    type MaxCandidates = MaxCandidates.T
    object MaxCandidates extends Newtype[Int, Pure]:
      private[catalogue] def lifted(raw: Int): MaxCandidates = carry(raw)
      private[catalogue] def rawOf(value: MaxCandidates): Int = unwrap(value)

    type SourcesPerName = SourcesPerName.T
    object SourcesPerName extends Newtype[Int, Pure]:
      private[catalogue] def lifted(raw: Int): SourcesPerName = carry(raw)
      private[catalogue] def rawOf(value: SourcesPerName): Int = unwrap(value)

    type NearFindingsLimit = NearFindingsLimit.T
    object NearFindingsLimit extends Newtype[Int, Pure]:
      private[catalogue] def lifted(raw: Int): NearFindingsLimit = carry(raw)
      private[catalogue] def rawOf(value: NearFindingsLimit): Int = unwrap(value)

  final case class NearFinding(
      id: Event.FindingRef.Id,
      citekey: Event.Citekey,
      km: Event.FindingRef.Km,
      yearGap: Event.FindingRef.YearGap
  )

  def searchNames(names: Vector[String], minChars: Weights.MinNameChars): Vector[String] =
    val generic =
      (EventTaxonomy.known.map(Event.Kind.rawOf) ++ EventTaxonomy.known.map(kind =>
        EventTaxonomy.Label.rawOf(EventTaxonomy.label(kind))
      ))
        .map(_.toLowerCase(Locale.ROOT))
        .toSet
    names
      .map(_.trim.replaceAll("\\s+", " "))
      .filter(n => n.length >= Weights.MinNameChars.rawOf(minChars) && !generic(n.toLowerCase(Locale.ROOT)))
      .distinctBy(_.toLowerCase(Locale.ROOT))
      .sortBy(n => (-n.length, n))

  type FindingWeight = FindingWeight.T
  object FindingWeight extends Newtype[Double, Pure]:
    private[catalogue] def lifted(raw: Double): FindingWeight = carry(raw)
    private[catalogue] def rawOf(value: FindingWeight): Double = unwrap(value)

  def findingWeight(f: NearFinding, w: Weights): FindingWeight =
    val space = if Weights.Km.rawOf(w.km) <= 0 then 0.0
    else (1.0 - Event.FindingRef.Km.rawOf(f.km) / Weights.Km.rawOf(w.km)).max(0.0)
    val time =
      if Weights.Years.rawOf(w.years) <= 0 then (if Event.FindingRef.YearGap.rawOf(f.yearGap) == 0 then 1.0 else 0.0)
      else (1.0 - Event.FindingRef.YearGap.rawOf(f.yearGap).toDouble / Weights.Years.rawOf(w.years)).max(0.0)
    FindingWeight.lifted(space * time)

  def candidates(
      eventId: Event.Id,
      near: Vector[NearFinding],
      named: Map[Event.Citekey, Vector[Event.Candidate.Passage]],
      w: Weights
  ): Vector[Event.Candidate] =
    val byCk = near.groupBy(_.citekey)
    (byCk.keySet ++ named.keySet).toVector
      .flatMap { ck =>
        val fs = byCk
          .getOrElse(ck, Vector.empty)
          .sortBy(f =>
            (
              Event.FindingRef.YearGap.rawOf(f.yearGap),
              Event.FindingRef.Km.rawOf(f.km),
              Event.FindingRef.Id.rawOf(f.id)
            )
          )
        val ps = named.getOrElse(ck, Vector.empty)
        val fScore = (fs.map(f => FindingWeight.rawOf(findingWeight(f, w))).sum * Weights.Finding.rawOf(w.finding))
          .min(Weights.Finding.rawOf(w.finding))
        val nScore =
          if ps.isEmpty then 0.0 else Weights.Name.rawOf(w.name) * (1.0 + 0.1 * (ps.size - 1).min(4))
        val score = BigDecimal(fScore + nScore).setScale(3, BigDecimal.RoundingMode.HALF_UP).toDouble
        val reasons =
          Option
            .when(ps.nonEmpty)(
              s"names it ${count(ps.size.toLong, "time")}: " +
                ps.map(p => s"\"${Event.Candidate.Passage.Quote.rawOf(p.quote)}\"").distinct.take(3).mkString(", ")
            )
            .toVector ++
            Option
              .when(fs.nonEmpty) {
                val nearest = fs.map(f => Event.FindingRef.Km.rawOf(f.km)).min
                val overlap = fs.count(f => Event.FindingRef.YearGap.rawOf(f.yearGap) == 0)
                s"${count(fs.size.toLong, "finding")} within ${round(fs.map(f => Event.FindingRef.Km.rawOf(f.km)).max)} km (nearest ${round(nearest)} km)" +
                  (if overlap > 0 then s", $overlap overlapping in time"
                   else s", nearest in time ${fs.map(f => Event.FindingRef.YearGap.rawOf(f.yearGap)).min} years apart")
              }
              .toVector
        Option
          .when(score >= Weights.MinScore.rawOf(w.minScore))(
            Event.Candidate(
              eventId = eventId,
              citekey = ck,
              score = Event.Candidate.Score.lifted(score),
              status = Event.Candidate.Status.Proposed,
              findings = fs.map(f => Event.Candidate.Finding.lifted(Event.FindingRef.Id.rawOf(f.id))),
              passages = ps,
              reasons = reasons.map(Event.Candidate.Reason.lifted(_)),
              title = None
            )
          )
          .toVector
      }
      .sortBy(c => (-Event.Candidate.Score.rawOf(c.score), Event.Citekey.rawOf(c.citekey)))
      .take(Weights.MaxCandidates.rawOf(w.maxCandidates).max(1))

  def attestationPassage(ps: Vector[Event.Candidate.Passage]): Option[Event.Candidate.Passage] =
    ps.sortBy(p => (-Event.Candidate.Passage.Name.rawOf(p.name).length, Event.Candidate.Passage.Start.rawOf(p.start)))
      .headOption

  private def count(n: Long, singular: String): String =
    if n == 1 then s"$n $singular" else s"$n ${singular}s"
