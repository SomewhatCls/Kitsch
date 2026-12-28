package de.nextinternet.kitsch.feature.navigation

import de.nextinternet.kitsch.domain.model.BrowseSort
import de.nextinternet.kitsch.feature.library.LibraryTab
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TabCategoryMemory @Inject constructor() {
    @Volatile
    var libraryTab: LibraryTab = LibraryTab.INSTALLED

    @Volatile
    var browseSort: BrowseSort = BrowseSort.POPULAR
}
