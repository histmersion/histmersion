package com.histmersion
package cli

object AllOrFirst:
  extension [A](as: List[A])
    def traverse[E, B](f: A => Either[E, B]): Either[E, List[B]] =
      as.foldRight[Either[E, List[B]]](Right(Nil))((a, acc) => f(a).flatMap(b => acc.map(b :: _)))
