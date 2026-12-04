package com.histmersion.util.nonempty

import scala.compiletime.asMatchable

final class NonEmptyVector[+A] private (private val elements: Vector[A]) derives CanEqual:
  def head: A = elements.head
  def tail: Vector[A] = elements.tail
  def last: A = elements.last
  def length: Int = elements.length
  def toVector: Vector[A] = elements
  def toList: List[A] = elements.toList
  def iterator: Iterator[A] = elements.iterator

  def map[B](f: A => B): NonEmptyVector[B] = NonEmptyVector(elements.map(f))
  def flatMap[B](f: A => NonEmptyVector[B]): NonEmptyVector[B] = NonEmptyVector(elements.flatMap(f(_).elements))
  def appended[B >: A](element: B): NonEmptyVector[B] = NonEmptyVector(elements.appended(element))
  def prepended[B >: A](element: B): NonEmptyVector[B] = NonEmptyVector(elements.prepended(element))
  def concat[B >: A](other: NonEmptyVector[B]): NonEmptyVector[B] = NonEmptyVector(elements ++ other.elements)
  def appendedAll[B >: A](other: Vector[B]): NonEmptyVector[B] = NonEmptyVector(elements ++ other)
  def distinct: NonEmptyVector[A] = NonEmptyVector(elements.distinct)
  def sorted[B >: A](using ordering: Ordering[B]): NonEmptyVector[B] = NonEmptyVector(elements.sorted(using ordering))
  def filter(keep: A => Boolean): Option[NonEmptyVector[A]] = NonEmptyVector.from(elements.filter(keep))
  def exists(test: A => Boolean): Boolean = elements.exists(test)
  def forall(test: A => Boolean): Boolean = elements.forall(test)
  def contains[B >: A](element: B): Boolean = elements.contains(element)
  def reduceLeft[B >: A](combine: (B, A) => B): B = elements.reduceLeft(combine)

  override def equals(other: Any): Boolean = other.asMatchable match
    case that: NonEmptyVector[?] => elements.sameElements[Any](that.elements)
    case _                       => false

  override def hashCode: Int = elements.hashCode

  override def toString: String = elements.mkString("NonEmptyVector(", ", ", ")")

object NonEmptyVector:
  def of[A](head: A, rest: A*): NonEmptyVector[A] = NonEmptyVector(head +: rest.toVector)
  def one[A](element: A): NonEmptyVector[A] = NonEmptyVector(Vector(element))
  def from[A](elements: Seq[A]): Option[NonEmptyVector[A]] =
    Option.when(elements.nonEmpty)(NonEmptyVector(elements.toVector))
  def prepend[A](head: A, tail: Seq[A]): NonEmptyVector[A] = NonEmptyVector(head +: tail.toVector)
