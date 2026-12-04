package com.histmersion.domain.kernel.database

import com.histmersion.domain.kernel.problem.Problems
import scala.util.NotGiven

trait Transactor:
  def read[A](work: ReadTx ?=> A)(using NotGiven[ReadTx]): A
  def write[A](work: WriteTx ?=> Either[Problems, A])(using NotGiven[ReadTx]): Either[Problems, A]
