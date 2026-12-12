package com.histmersion
package domain.research.verified.critique

final case class Check(
    src: Work,
    dst: Work,
    challenges: Boolean,
    refutes: Boolean,
    updates: Boolean,
    superseded: Boolean,
    state: State
)
