package com.histmersion
package util.database

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems

import scala.util.NotGiven

trait SharedTransactor:
  def atomically[A](work: => Either[Problems, A])(using NotGiven[ReadTx]): Either[Problems, A]
  def readOnly[A](work: => Either[Problems, A])(using NotGiven[ReadTx]): Either[Problems, A]
