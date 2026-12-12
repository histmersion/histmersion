package com.histmersion
package server.views

import api.library.search.Search
import domain.kernel.problem.Problems
import domain.library.SearchControllers
import domain.library.search.Filter
import domain.research.articles.ListControllers

final class ArticleFilters extends ListControllers.Filtering:
  def parsed(asked: Search.Asked): Either[Problems, Filter] = SearchControllers.parsed(asked)
