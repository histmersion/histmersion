package com.histmersion.util.storage

import com.histmersion.kernel.{Newtype, Refusal}

type Key = Key.T

object Key extends Newtype[String, Relative]:
  val Root: Key = Key("")

  extension (key: Key)
    def /(child: Key): Key =
      if key.isRoot then child else if child.isRoot then key else joined(above = key, below = child)
    def parent: Key = segmentsOf(key).dropRight(1).foldLeft(Root)((above, segment) => above / segment)
    def name: Key = segmentsOf(key).lastOption.getOrElse(Root)
    def segments: Vector[Key] = segmentsOf(key)
    private[storage] def isRoot: Boolean = unwrap(key).isEmpty
    private[storage] def within(prefix: Key): Boolean =
      prefix.isRoot || unwrap(key) == unwrap(prefix) || unwrap(key).startsWith(unwrap(prefix) + "/")
    private[storage] def text: String = unwrap(key)

  private[storage] def parsed(text: String): Either[Refusal[Key], Key] = refine(text)

  private def joined(above: Key, below: Key): Key = wrapped(unwrap(above) + "/" + unwrap(below))

  private def segmentsOf(key: Key): Vector[Key] =
    if key.isRoot then Vector.empty else unwrap(key).split('/').toVector.map(wrapped)

  private def wrapped(text: String): Key = refine(text).getOrElse(Root)
