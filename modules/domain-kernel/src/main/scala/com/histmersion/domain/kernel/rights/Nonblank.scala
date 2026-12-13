package com.histmersion
package domain.kernel.rights

import io.github.iltotore.iron.constraint.string.Match

type Nonblank = Match["(?s)[^\\x00-\\x20](?:.*[^\\x00-\\x20])?"]
