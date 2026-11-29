package com.histmersion
package domain

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.string.Match

type ItemKind = ItemKind.T

object ItemKind extends Newtype[String, Match["[a-z][a-z-]*"]]
