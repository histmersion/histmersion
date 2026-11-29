package com.histmersion
package util.data.maintenance

import io.github.iltotore.iron.*

type CacheName = CacheName.T
object CacheName extends Newtype[String, Pure]
