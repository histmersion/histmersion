package com.histmersion
package util.database

import domain.kernel.problem.Problems

final class InMemorySharedTransactionSuite extends SharedTransactionContract:
  protected def fixture(use: SharedTransactionContract.Fixture => Unit): Unit =
    val memory = SharedMemory()
    use(SharedTransactionContract.Fixture(memory, first = MemoryFeature(memory), second = MemoryFeature(memory)))

  final private class MemoryFeature(memory: SharedMemory) extends SharedTransactionContract.Feature:
    private val state: SharedState[Vector[Int]] = memory.cell(Vector.empty[Int])

    def add(value: Int): Either[Problems, Unit] =
      val _ = state.updateAndGet(_ :+ value)
      Right(())

    def values: Vector[Int] = state.get()
    def snapshotValues: Vector[Int] = state.get()

    def refuse(problems: Problems): Either[Problems, Unit] = state.joined(Left(problems))
    def missing(problems: Problems): Either[Problems, Unit] = Left(problems)
    def composedRefusal(problems: Problems): Either[Problems, Unit] = state.atomically {
      val _ = add(1)
      Left(problems)
    }
    def readOnlyRefusal(problems: Problems): Either[Problems, Unit] = state.readOnly(Left(problems))
    private def committedChild: Either[Problems, Unit] = state.atomically(add(1))
    def ordinaryRefusal(problems: Problems): Either[Problems, Unit] = state.joined {
      val _ = committedChild
      Left(problems)
    }
