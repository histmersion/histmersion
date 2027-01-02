package com.histmersion
package server

@main def copyCatalogueServer(databaseName: String, port: Int): Unit =
  CopyCatalogue.run(databaseName, port)
