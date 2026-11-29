package com.histmersion
package util.jobs

trait WorkCarrier:
  def carryWork(work: () => Unit): () => Unit

object WorkCarrier:
  val none: WorkCarrier = work => work
