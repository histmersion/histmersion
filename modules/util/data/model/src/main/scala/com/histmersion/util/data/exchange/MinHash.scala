package com.histmersion
package util.data.exchange

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.{Greater, Positive}

import scala.util.hashing.MurmurHash3

final case class MinHash(minima: Vector[MinHash.Minimum]) derives CanEqual:
  def similarity(other: MinHash): Fingerprint.Similarity = Fingerprint.Similarity.sketches(one = this, other = other)

object MinHash:
  type Size = Size.T
  object Size extends Newtype[Int, Greater[-1]]

  type Shingle = Shingle.T
  object Shingle extends Newtype[Int, Positive]

  type Seed = Seed.T
  object Seed extends Newtype[Int, Pure]:
    private[MinHash] def permuted(value: Seed, index: Int): Int = unwrap(value) * index

  type Minimum = Minimum.T
  object Minimum extends Newtype[Int, Pure]:
    private[exchange] def of(value: Int): Minimum = carry(value)

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def sketch(text: Text, size: Size, shingle: Shingle, seed: Seed): MinHash =
      val words = Fingerprint.Text.tokens(Fingerprint.Text.lift.carried(text)).map(word => unwrap(lift.carried(word)))
      val width = Number.shingle(shingle)
      val shingles = if words.size <= width then Iterator.single(words.mkString(" "))
      else words.sliding(width).map(_.mkString(" "))
      val minima = Array.fill(Number.size(size))(Int.MaxValue)
      shingles.foreach { words =>
        val hash = MurmurHash3.stringHash(words)
        minima.indices.foreach { index =>
          val candidate = MurmurHash3.mix(hash, Seed.permuted(seed, index))
          if candidate < minima(index) then minima(index) = candidate
        }
      }
      MinHash(minima.toVector.map(Minimum.of))

  private object Number extends Newtype[Int, Pure]:
    private[MinHash] def size(value: Size): Int = unwrap(lift.carried(value))
    private[MinHash] def shingle(value: Shingle): Int = unwrap(lift.carried(value))
