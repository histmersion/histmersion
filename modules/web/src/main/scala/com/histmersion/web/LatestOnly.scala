package com.histmersion
package web

import org.scalajs.dom

import scala.scalajs.js
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
final class LatestOnly[A](run: (A, () => Unit) => Unit):
  private var busy = false
  private var waiting: Option[A] = None

  def apply(a: A): Unit =
    if busy then waiting = Some(a)
    else start(a)

  def drop(): Unit = waiting = None

  private def start(a: A): Unit =
    busy = true
    run(
      a,
      () => {
        busy = false
        val next = waiting
        waiting = None
        next.foreach(start)
      }
    )
