package com.histmersion
package domain.kernel.database

import domain.kernel.problem.Problems

import munit.FunSuite

import scala.util.NotGiven

final class TransactorSuite extends FunSuite:
  private object Recording extends Transactor:
    def read[A](work: ReadTx ?=> A)(using NotGiven[ReadTx]): A = work(using new WriteTx {})
    def snapshot[A](work: ReadTx ?=> A)(using NotGiven[ReadTx]): A = work(using new WriteTx {})
    def write[A](work: WriteTx ?=> Either[Problems, A])(using NotGiven[ReadTx]): Either[Problems, A] =
      work(using new WriteTx {})

  test("a read answers its work's result"):
    assertEquals(Recording.read(summon[ReadTx].hashCode == summon[ReadTx].hashCode), true)

  test("a snapshot answers detached work without permitting nested or writing transactions"):
    assertEquals(Recording.snapshot(42), 42)
    assert(compileErrors("Recording.snapshot(Recording.read(1))").contains("NotGiven"))
    assert(compileErrors("Recording.read(Recording.snapshot(1))").contains("NotGiven"))
    assert(compileErrors("Recording.snapshot(summon[WriteTx])").nonEmpty)

  test("a transaction cannot be opened inside another"):
    val errors = compileErrors("Recording.read(Recording.read(1))")
    assert(errors.contains("NotGiven"), errors)

  test("a write needs a write transaction: a read's work cannot write"):
    val errors = compileErrors("Recording.read(summon[WriteTx])")
    assert(errors.nonEmpty, errors)
