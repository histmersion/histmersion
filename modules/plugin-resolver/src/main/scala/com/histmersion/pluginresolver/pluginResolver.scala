package com.histmersion
package pluginresolver

import util.console.Console

@main def pluginResolver(arguments: String*): Unit =
  System.exit(Resolver.run(arguments.toList, Console.standard))
