package com.histmersion
package pluginresolver

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.all.*

type ModuleVersion = ModuleVersion.T
object ModuleVersion extends Newtype[String, MavenNameRule]
