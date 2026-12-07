package com.histmersion.domain.catalogue.gazetteer

import java.text.Normalizer

object LatinFold:
  private def Multi: Map[Char, String] = Map(
    'Æ' -> "AE", 'æ' -> "ae", 'Þ' -> "TH", 'þ' -> "th", 'ß' -> "ss", 'ẞ' -> "ss",
    'Œ' -> "OE", 'œ' -> "oe", 'Ĳ' -> "IJ", 'ĳ' -> "ij", 'Ǆ' -> "DZ", 'ǅ' -> "Dz", 'ǆ' -> "dz",
    'Ǉ' -> "LJ", 'ǈ' -> "Lj", 'ǉ' -> "lj", 'Ǌ' -> "NJ", 'ǋ' -> "Nj", 'ǌ' -> "nj",
    'Ǣ' -> "AE", 'ǣ' -> "ae", 'Ǳ' -> "DZ", 'ǲ' -> "Dz", 'ǳ' -> "dz", 'Ǽ' -> "AE", 'ǽ' -> "ae",
    'Đ' -> "D", 'đ' -> "d", 'Ħ' -> "H", 'ħ' -> "h", 'Ł' -> "L", 'ł' -> "l", 'Ø' -> "O", 'ø' -> "o",
    'Ŋ' -> "N", 'ŋ' -> "n", 'ĸ' -> "k", 'Ƣ' -> "OI", 'Ơ' -> "O", 'ơ' -> "o", 'Ư' -> "U", 'ư' -> "u",
    'Ɨ' -> "I", 'Ƙ' -> "K", 'ƙ' -> "k", 'ƚ' -> "l", 'Ɲ' -> "N", 'ƞ' -> "n", 'Ɵ' -> "O",
    'Ƥ' -> "P", 'ƥ' -> "p", 'ƫ' -> "t", 'Ƭ' -> "T", 'ƭ' -> "t", 'Ʈ' -> "T", 'Ʋ' -> "V",
    'Ƴ' -> "Y", 'ƴ' -> "y", 'Ƶ' -> "Z", 'ƶ' -> "z", 'Ʒ' -> "EZ", 'ʒ' -> "ez", 'Ƹ' -> "EZ", 'ƹ' -> "ez", 'ƺ' -> "ez",
    'Ȝ' -> "Y", 'ȝ' -> "y", 'Ƞ' -> "O", 'ȡ' -> "o", 'Ȥ' -> "Z", 'ȥ' -> "z",
    'ȴ' -> "l", 'ȵ' -> "n", 'ȶ' -> "t", 'ȷ' -> "j",
    'Ƀ' -> "B", 'Ʉ' -> "U", 'Ɇ' -> "E", 'ɇ' -> "e", 'Ɉ' -> "J", 'ɉ' -> "j", 'Ɍ' -> "R", 'ɍ' -> "r", 'Ɏ' -> "Y", 'ɏ' -> "y",
    'Ɠ' -> "G", 'Ɣ' -> "g", 'Ǥ' -> "G", 'ǥ' -> "g", 'Ǧ' -> "G", 'ǧ' -> "g", 'Ǩ' -> "K", 'ǩ' -> "k",
    'Ǫ' -> "O", 'ǫ' -> "o", 'Ǭ' -> "O", 'ǭ' -> "o", 'ǰ' -> "j", 'Ǵ' -> "G", 'ǵ' -> "g", 'Ǹ' -> "N", 'ǹ' -> "n",
    'ƀ' -> "b", 'Ɓ' -> "B", 'Ƈ' -> "C", 'ƈ' -> "c", 'Ɖ' -> "D", 'Ɗ' -> "D", 'Ƒ' -> "F", 'ƒ' -> "f", 'Ɨ' -> "I",
    'Ʃ' -> "I", 'ƪ' -> "I", 'Ƭ' -> "T", 'Ʈ' -> "T"
  )

  private[gazetteer] def foldChar(c: Char): Option[String] =
    Multi.get(c).orElse {
      val decomposed = Normalizer.normalize(c.toString, Normalizer.Form.NFD)
      val kept = decomposed.filterNot(ch => Character.getType(ch) == Character.NON_SPACING_MARK)
      if kept.length == 1 && kept.charAt(0) == c then Some(c.toString) else Some(kept.toString)
    }
