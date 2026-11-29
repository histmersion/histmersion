package com.histmersion
package api.jobs
import io.github.iltotore.iron.*

type JobKindName = JobKindName.T
object JobKindName extends Newtype[String, Pure]
