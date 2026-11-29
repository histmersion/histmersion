package com.histmersion
package upstreams.identifiers

import io.github.iltotore.iron.constraint.any.Pure

type Md5 = Md5.T

object Md5 extends Newtype[String, Pure]
