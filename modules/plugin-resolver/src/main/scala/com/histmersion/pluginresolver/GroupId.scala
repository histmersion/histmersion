package com.histmersion
package pluginresolver

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.all.*

type GroupId = GroupId.T
object GroupId extends Newtype[String, MavenNameRule]
