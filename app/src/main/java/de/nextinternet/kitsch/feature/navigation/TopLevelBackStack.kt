package de.nextinternet.kitsch.feature.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList

class TopLevelBackStack<T : Any>(startKey: T) {

    private val topLevelStacks: LinkedHashMap<T, SnapshotStateList<T>> = linkedMapOf(
        startKey to mutableStateListOf(startKey)
    )

    var topLevelKey: T by mutableStateOf(startKey)
        private set

    val backStack: SnapshotStateList<T> = mutableStateListOf(startKey)

    private fun updateBackStack() {
        backStack.apply {
            clear()
            addAll(topLevelStacks.flatMap { it.value })
        }
    }

    fun selectTopLevel(key: T) {
        if (topLevelStacks[key] == null) {
            topLevelStacks[key] = mutableStateListOf(key)
        } else {
            val existing = topLevelStacks.remove(key)
            if (existing != null) {
                topLevelStacks[key] = existing
            }
        }
        topLevelKey = key
        updateBackStack()
    }

    fun navigate(key: T) {
        val currentStack = topLevelStacks[topLevelKey] ?: return
        // Avoid stacking duplicate detail screens consecutively; replace if top is Detail
        if (key is KitschNavKey.Detail && currentStack.lastOrNull() is KitschNavKey.Detail) {
            currentStack[currentStack.lastIndex] = key
        } else {
            currentStack.add(key)
        }
        updateBackStack()
    }

    fun push(key: T) {
        val currentStack = topLevelStacks[topLevelKey] ?: return
        if (currentStack.lastOrNull() == key) return
        currentStack.add(key)
        updateBackStack()
    }

    fun popBackStack(): Boolean {
        val currentStack = topLevelStacks[topLevelKey] ?: return false
        if (currentStack.size > 1) {
            currentStack.removeAt(currentStack.lastIndex)
            updateBackStack()
            return true
        }
        if (topLevelStacks.size > 1) {
            topLevelStacks.remove(topLevelKey)
            topLevelKey = topLevelStacks.keys.last()
            updateBackStack()
            return true
        }
        return false
    }

    fun popToRoot(key: T) {
        selectTopLevel(key)
        val stack = topLevelStacks[key] ?: return
        while (stack.size > 1) {
            stack.removeAt(stack.lastIndex)
        }
        updateBackStack()
    }
}
