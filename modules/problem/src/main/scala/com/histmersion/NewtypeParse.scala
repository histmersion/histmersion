package com.histmersion

import com.histmersion.util.problem.{Problem, Problems}
import hearth.typename.TypeName

extension [A, C](newtype: Newtype[A, C])
  def parse(raw: A)(using TypeName[newtype.T]): Either[Problems, newtype.T] =
    newtype.checked(raw).left.map(Problem.Invalid.malformed)
