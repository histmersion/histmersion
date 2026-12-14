package com.histmersion
package domain.media.covers

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

object CoverChoice:
  enum Pick derives CanEqual:
    case Calibre(cover: Local)
    case OpenLibrary(key: Key)

  enum Key derives CanEqual:
    case Isbn(value: CoverChoice.Isbn)
    case Oclc(value: CoverChoice.Oclc)

  type Local = Local.T
  object Local extends Newtype[String, Pure]:
    def nonblank(cover: Local): Option[Local] =
      Option(unwrap(cover).trim).filter(_.nonEmpty).map(carry)

  type Isbn = Isbn.T
  object Isbn extends Newtype[String, Pure]:
    def normalised(value: Isbn): Option[Isbn] =
      val text = unwrap(value).trim.toUpperCase(Locale.ROOT).filter(char => char.isDigit || char == 'X')
      val valid = text.length match
        case 10 => text.take(9).forall(_.isDigit)
        case 13 => text.forall(_.isDigit)
        case _  => false
      Option.when(valid)(carry(text))

  type Oclc = Oclc.T
  object Oclc extends Newtype[String, Pure]:
    def normalised(value: Oclc): Option[Oclc] =
      val digits = unwrap(value).trim.dropWhile(char => !char.isDigit).takeWhile(_.isDigit).dropWhile(_ == '0')
      Option(digits).filter(_.nonEmpty).map(carry)

  def choose(local: Option[Local], isbns: Vector[Isbn], oclc: Option[Oclc]): Option[Pick] =
    local
      .flatMap(Local.nonblank)
      .map(Pick.Calibre.apply)
      .orElse(isbns.flatMap(Isbn.normalised).headOption.map(isbn => Pick.OpenLibrary(Key.Isbn(isbn))))
      .orElse(oclc.flatMap(Oclc.normalised).map(number => Pick.OpenLibrary(Key.Oclc(number))))
