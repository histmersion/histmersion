package com.histmersion.domain.library.citations

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

trait Articles:
  def titles(names: Set[Edge.Name]): Either[Problems, Map[Edge.Name, Articles.Title]]

object Articles:
  type Title = Title.T
  object Title extends Newtype[String, Pure]

  def none: Articles = Known(Map.empty)

  final class Known(titled: Map[Edge.Name, Title]) extends Articles:
    def titles(names: Set[Edge.Name]): Either[Problems, Map[Edge.Name, Title]] =
      Right(titled.filter((name, _) => names.contains(name)))
