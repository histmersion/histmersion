package com.histmersion
package pluginresolver

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.all.*

type ArtifactId = ArtifactId.T
object ArtifactId extends Newtype[String, MavenNameRule]
