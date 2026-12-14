package com.histmersion
package kernel

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

final class Like private (val pattern: Like.Pattern, tokens: Vector[Like.Token], folding: Like.Folding):
  def matches[T, C](value: T)(using lift: Newtype.Lift[T, String, C]): Boolean =
    val text = Like.folded(lift.raw(value), folding).codePoints().toArray
    var position = 0
    var current = 0
    var star = -1
    var retry = 0
    var accepted = true
    while position < text.length && accepted do
      if current < tokens.size && tokens(current) == Like.Token.Many then
        star = current
        current += 1
        retry = position
      else
        val matched = current < tokens.size && (tokens(current) match
          case Like.Token.One           => true
          case Like.Token.Literal(code) => code == text(position)
          case Like.Token.Many          => false)
        if matched then
          position += 1
          current += 1
        else if star >= 0 then
          retry += 1
          position = retry
          current = star + 1
        else accepted = false
    while current < tokens.size && tokens(current) == Like.Token.Many do current += 1
    accepted && current == tokens.size

object Like:
  enum Folding derives CanEqual:
    case Ascii, Unicode

  private def folded(text: String, folding: Folding): String = folding match
    case Folding.Ascii =>
      text.map(character => if character <= '\u007f' then Character.toLowerCase(character) else character)
    case Folding.Unicode => text.toLowerCase(Locale.ROOT)

  type Pattern = Pattern.T
  object Pattern extends Newtype[String, Pure]:
    private[Like] def written(text: String): Pattern = carry(text)

  private[kernel] enum Token derives CanEqual:
    case Literal(code: Int)
    case One, Many

  def of[T, C](query: T)(using lift: Newtype.Lift[T, String, C]): Option[Like] =
    of(query, Folding.Unicode)

  def of[T, C](query: T, folding: Folding)(using lift: Newtype.Lift[T, String, C]): Option[Like] =
    val text = lift.raw(query).trim
    Option.when(text.nonEmpty) {
      val pattern = Pattern.written(s"%$text%")
      val codes = folded(Pattern.lift.raw(pattern), folding).codePoints().toArray
      val tokens = Vector.newBuilder[Token]
      var index = 0
      while index < codes.length do
        val code = codes(index)
        val token =
          if code == '\\'.toInt && index + 1 < codes.length then
            index += 1
            Token.Literal(codes(index))
          else if code == '%'.toInt then Token.Many
          else if code == '_'.toInt then Token.One
          else Token.Literal(code)
        val _ = tokens.addOne(token)
        index += 1
      Like(pattern, tokens.result(), folding)
    }
