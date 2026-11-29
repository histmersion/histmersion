package com.histmersion
package web

import com.raquo.laminar.api.L.*
import org.scalajs.dom

import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success, Try}

final class Latest:
  private var newest = 0

  def start(): Int = { newest += 1; newest }

  def isCurrent(ticket: Int): Boolean = ticket == newest

  def cancel(): Unit = { val _ = start() }

  def onCurrent[A](f: Future[A])(k: Try[A] => Unit)(using ExecutionContext): Unit =
    val ticket = start()
    f.onComplete(r => if isCurrent(ticket) then k(r))

  def apply[A](f: Future[A])(ok: A => Unit, failed: String => Unit)(using ExecutionContext): Unit =
    val ticket = start()
    f.onComplete(r => if isCurrent(ticket) then answer(r, ok, failed))

  private[web] def answer[A](r: Try[A], ok: A => Unit, failed: String => Unit): Unit = r match
    case Success(a) => ok(a)
    case Failure(e) => failed(Option(e.getMessage).filter(_.nonEmpty).getOrElse(e.toString))
