package com.histmersion.util.storage

import io.github.iltotore.iron.constraint.string.Match

type Relative = Match["|(?!\\.{1,2}(/|$))[^/\\\\\\x00]+(/(?!\\.{1,2}(/|$))[^/\\\\\\x00]+)*"]
