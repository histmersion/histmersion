package com.histmersion.api.library.canary

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import org.acme.derivation.Collections

final class Shelf(books: Vector[Shelf.Book]):
  def body[A](using codec: JsonValueCodec[A]): JsonValueCodec[A] = codec
  def bounded: Shelf.Count = Shelf.Count(Collections.bounded(books.size))

object Shelf:
  final class Book
  final class Count(size: Int):
    override def toString: String = size.toString
