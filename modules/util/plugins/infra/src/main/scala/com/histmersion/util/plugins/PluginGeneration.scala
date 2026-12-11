package com.histmersion
package util.plugins

object PluginGeneration:
  extension [A](contribution: Staged.Contribution[A])
    def lend[B](use: [C^] => A^{C} => B): B = use(contribution.stored.head)
