package com.histmersion
package util.jobs

trait Pinning extends WorkCarrier:
  def pinned[A](f: => A): A

  def carry[A](f: => A): Carried[A]

  def carryWork(work: () => Unit): () => Unit =
    val carried = carry(work())
    () => carried.run()

object Pinning:
  val none: Pinning = new Pinning:
    def pinned[A](f: => A): A = f
    def carry[A](f: => A): Carried[A] = Carried(() => f, () => ())
