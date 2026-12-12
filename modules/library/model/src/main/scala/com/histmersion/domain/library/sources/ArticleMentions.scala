package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.Citekey
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

trait ArticleMentions:
  def of(citekey: Citekey): Either[Problems, Vector[ArticleMentions.Mention]]

object ArticleMentions:
  type Slug = Slug.T
  object Slug extends Newtype[String, Pure]

  type Title = Title.T
  object Title extends Newtype[String, Pure]

  final case class Mention(slug: Slug, title: Option[Title])

  final case class Noting(citekey: Citekey, title: Source.Title)

  def none: ArticleMentions = Known(Map.empty)

  final class Known(mentioned: Map[Citekey, Vector[Mention]]) extends ArticleMentions:
    def of(citekey: Citekey): Either[Problems, Vector[Mention]] = Right(mentioned.getOrElse(citekey, Vector.empty))
