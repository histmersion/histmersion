package com.histmersion
package server

import com.histmersion.config.*
import com.histmersion.domain.*
import com.vladsch.flexmark.parser.Parser
import com.vladsch.flexmark.ext.tables.TablesExtension
import com.vladsch.flexmark.util.data.{DataHolder, MutableDataSet}
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.UtilCommon)
object MarkdownFlavor:
  val options: DataHolder =
    val o = new MutableDataSet()
    o.set(Parser.EXTENSIONS, java.util.List.of(TablesExtension.create()))
    o.set(TablesExtension.COLUMN_SPANS, java.lang.Boolean.FALSE)
    o.set(TablesExtension.APPEND_MISSING_COLUMNS, java.lang.Boolean.TRUE)
    o.set(TablesExtension.DISCARD_EXTRA_COLUMNS, java.lang.Boolean.TRUE)
    o.set(TablesExtension.HEADER_SEPARATOR_COLUMN_MATCH, java.lang.Boolean.TRUE)
    o.toImmutable

  val parser: Parser = Parser.builder(options).build()
