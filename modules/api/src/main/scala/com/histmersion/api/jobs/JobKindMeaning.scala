package com.histmersion
package api.jobs
import io.github.iltotore.iron.*

type JobKindMeaning = JobKindMeaning.T
object JobKindMeaning extends Newtype[String, Pure]
