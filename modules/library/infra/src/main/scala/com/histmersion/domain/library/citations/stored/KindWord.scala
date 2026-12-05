package com.histmersion.domain.library.citations.stored

import com.histmersion.domain.library.citations.Edge
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type KindWord = KindWord.T
object KindWord extends Newtype[String, Pure]:
  def of(kind: Edge.Kind): KindWord = carry(kind match
    case Edge.Kind.Challenges      => "challenges"
    case Edge.Kind.Cites           => "cites"
    case Edge.Kind.CompilationOf   => "compilation_of"
    case Edge.Kind.Confirms        => "confirms"
    case Edge.Kind.FoundationalFor => "foundational_for"
    case Edge.Kind.References      => "references"
    case Edge.Kind.Refutes         => "refutes"
    case Edge.Kind.ReviewOf        => "review_of"
    case Edge.Kind.SupersededBy    => "superseded_by"
    case Edge.Kind.Supersedes      => "supersedes"
    case Edge.Kind.Updates         => "updates"
    case Edge.Kind.Verifies        => "verifies")

  def disagreeing: Vector[KindWord] = Edge.Kind.values.toVector.filter(_.stance == Edge.Stance.Disagrees).map(of)

  extension (word: KindWord) def kind: Option[Edge.Kind] = Edge.Kind.values.find(kind => of(kind) == word)
