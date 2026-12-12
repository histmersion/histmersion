package com.histmersion.domain.library.acquisition

import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.citations.Edge
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Locale

final case class Followup(
    title: Option[Work.Title],
    year: Option[Year],
    doi: Option[Work.Doi],
    arxiv: Option[Work.ArxivId],
    citedBy: Option[Work.Count],
    influence: Followup.Influence,
    intents: Vector[Followup.Intent],
    contexts: Vector[Followup.Context]
):
  def proposed(target: Option[Year]): Followup.Kind = Followup.Kind.classified(this, target)

  private[acquisition] def strong: Boolean = intents.exists(Followup.Intent.strong)

object Followup:
  type Intent = Intent.T
  object Intent extends Newtype[String, Pure]:
    private[Followup] def strong(intent: Intent): Boolean =
      val word = unwrap(intent).toLowerCase(Locale.ROOT)
      word == "result" || word == "methodology"

  type Context = Context.T
  object Context extends Newtype[String, Pure]:
    def cut(written: Work.Written, length: Reference.Length): Context =
      carry(written.text.replaceAll("\\s+", " ").take(Reference.Length.chars(length)))
    private[Followup] def lowered(contexts: Vector[Context]): String =
      contexts.map(context => unwrap(context)).mkString(" ").toLowerCase(Locale.ROOT)

  enum Influence derives CanEqual:
    case Influential, Background

  enum Backend derives CanEqual:
    case SemanticScholar, Openalex

  final case class Listed(backend: Backend, followups: Vector[Followup])

  final case class Proposed(followup: Followup, kind: Kind, citekey: Option[Citekey])

  enum Kind(val edge: Edge.Kind) derives CanEqual:
    case Refutes extends Kind(Edge.Kind.Refutes)
    case Supersedes extends Kind(Edge.Kind.Supersedes)
    case Challenges extends Kind(Edge.Kind.Challenges)
    case Confirms extends Kind(Edge.Kind.Confirms)
    case Cites extends Kind(Edge.Kind.Cites)

  object Kind:
    private val newerBy = 5L
    private val refutes: Vector[String] = Vector(
      "refut",
      "disprov",
      "contradict",
      "falsif",
      "not replicat",
      "not be replicat",
      "fails to replicate",
      "failed to reproduce",
      "no support for",
      "no evidence for",
      "cannot be sustained",
      "is untenable",
      "demonstrably wrong"
    )
    private val supersedes: Vector[String] =
      Vector("supersed", "obsolete", "outdated", "superseded by", "has been replaced", "no longer tenable")
    private val revises: Vector[String] =
      Vector("revis", "updat", "reanalys", "re-analys", "reanalyz", "larger dataset", "more data", "extend")
    private val challenges: Vector[String] = Vector(
      "challeng",
      "question",
      "dispute",
      "criticis",
      "criticiz",
      "problematic",
      "contrary to",
      "at odds with",
      "inconsisten",
      "however",
      "but see",
      "contra "
    )
    private val confirms: Vector[String] =
      Vector(
        "confirm",
        "corroborat",
        "consistent with",
        "in agreement",
        "support",
        "replicat",
        "as shown by",
        "in line with"
      )

    def classified(followup: Followup, target: Option[Year]): Kind =
      val text = Context.lowered(followup.contexts)
      def has(cues: Vector[String]): Boolean = cues.exists(text.contains)
      val newer = followup.year.zip(target).exists((citing, cited) => citing.elapsedSince(cited) >= newerBy)
      if has(refutes) then Refutes
      else if has(supersedes) then Supersedes
      else if followup.influence == Influence.Influential && followup.strong && newer && has(revises) then Supersedes
      else if has(challenges) then Challenges
      else if has(confirms) then Confirms
      else Cites

  def ranked(followups: Vector[Followup]): Vector[Followup] =
    followups.sortBy(followup =>
      (
        if followup.influence == Influence.Influential then 0 else 1,
        if followup.strong then 0 else 1,
        -followup.year.fold(0L)(_.rawValue)
      )
    )

  def since(followups: Vector[Followup], from: Option[Year]): Vector[Followup] =
    followups.filter(followup => from.forall(first => followup.year.forall(year => !first.follows(year))))
