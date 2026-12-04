package com.histmersion.kernel

final case class Refusal[T](newtype: Newtype.Name, reason: Refusal.Reason) derives CanEqual

object Refusal:
  final class Reason private[kernel] (val text: String) derives CanEqual:
    override def toString: String = text
