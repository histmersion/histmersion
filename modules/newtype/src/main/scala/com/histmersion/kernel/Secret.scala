package com.histmersion.kernel

final class Secret[A] private (value: A):
  def map[B](transform: A -> B): Secret[B] = Secret(transform(value))
  def flatMap[B](transform: A -> Secret[B]): Secret[B] = transform(value)
  def reveal(using Secret.Use): A = value
  def verifies(offered: A)(check: (A, A) -> Boolean): Boolean = check(value, offered)
  override def toString: String = "Secret(hidden)"

object Secret:
  def apply[A](value: A): Secret[A] = new Secret(value)

  final class Use private[kernel] ()
