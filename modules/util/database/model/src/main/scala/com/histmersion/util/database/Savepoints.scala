package com.histmersion
package util.database

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems

import scala.util.NotGiven

trait Savepoints:
  def attempt[A](work: => Either[Problems, A])(using NotGiven[ReadTx]): Either[Problems, Either[Problems, A]]
