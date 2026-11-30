package com.histmersion
package domain.research

import io.github.iltotore.iron.constraint.any.Pure

object Drafting:
  object ArticleDraft:
    type Section = Section.T
    object Section extends Newtype[String, Pure]:
      def tidy(section: Option[Section]): Option[Section] =
        section.map(s => Section(s.value.trim)).filter(_.value.nonEmpty)

      extension (section: Section)
        def heads(line: String): Boolean =
          def bare(s: String) = s.replaceAll("^#+\\s*", "").trim.toLowerCase
          val t = line.trim
          t.startsWith("#") && bare(t) == bare(section.value)
