package com.histmersion.upstreams.jats

import com.histmersion.plugin.api.Plugin

type Jats = Jats.T

object Jats extends Plugin.Value[String]:
  extension (jats: Jats)
    def article: Jats.Shape =
      if prolog.findPrefixOf(jats.plain).isDefined then Shape.Article else Shape.Other

  enum Shape derives CanEqual:
    case Article, Other

  private def prolog =
    """(?s)﻿?\s*(?:<\?.*?\?>\s*|<!--.*?-->\s*|<!DOCTYPE[^\[>]*(?:\[.*?\])?\s*>\s*)*<article[\s>/]""".r
