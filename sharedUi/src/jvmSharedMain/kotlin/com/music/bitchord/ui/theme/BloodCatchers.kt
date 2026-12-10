package com.music.bitchord.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * The Vampire theme's blood (docs/SILVERFY_THEMES.md) lands on things: artwork,
 * cards, the player's controls, and fills the progress line. Which things is
 * said here, by the pages themselves, with [bloodCatcher] and [bloodTrack].
 *
 * Nothing here draws or costs a frame. A marked node only adds itself to
 * [BloodCatchers] while it is attached; whoever runs the blood (the phone's
 * overlay) reads their positions when it wants them, and under every other
 * theme nobody reads them at all.
 */

/** One thing on screen that blood can land on. */
class BloodCatcherNode internal constructor(
    var cornerRadius: Dp,
    var round: Boolean,
    var track: Boolean,
) : Modifier.Node(), GlobalPositionAwareModifierNode, CompositionLocalConsumerModifierNode {
    /** Where it is, once laid out; the same object for the node's whole life. */
    var coordinates: LayoutCoordinates? = null
        private set

    /** 0 for the page, higher for surfaces raised over it (the player). */
    var layer: Int = 0
        private set

    override fun onAttach() {
        layer = currentValueOf(LocalBloodLayer)
        BloodCatchers.add(this)
    }

    override fun onDetach() {
        BloodCatchers.remove(this)
        coordinates = null
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
    }
}

/** Every attached catcher. Touched on the main thread only. */
object BloodCatchers {
    private val nodes = LinkedHashSet<BloodCatcherNode>()

    /** Bumped on every change, so a reader can tell its copy is stale. */
    var version: Int = 0
        private set

    internal fun add(node: BloodCatcherNode) { nodes += node; version++ }
    internal fun remove(node: BloodCatcherNode) { nodes -= node; version++ }

    /** Calls [visit] for each catcher. Don't attach or detach nodes from inside it. */
    inline fun forEach(visit: (BloodCatcherNode) -> Unit) { snapshot().forEach(visit) }

    @PublishedApi
    internal fun snapshot(): Collection<BloodCatcherNode> = nodes
}

/**
 * Which surface the content belongs to: 0 for the page, 1 for the player sheet
 * raised over it, so blood under a covering player doesn't land on the page
 * hidden beneath.
 */
val LocalBloodLayer = staticCompositionLocalOf { 0 }

/** Lets the Vampire theme's blood land on this, coat it and run down it. */
fun Modifier.bloodCatcher(cornerRadius: Dp = 0.dp, round: Boolean = false): Modifier =
    this then BloodCatcherElement(cornerRadius, round, track = false)

/** The progress line the Vampire theme's blood fills, as far as the song has played. */
fun Modifier.bloodTrack(): Modifier = this then BloodCatcherElement(0.dp, round = false, track = true)

private data class BloodCatcherElement(
    val cornerRadius: Dp,
    val round: Boolean,
    val track: Boolean,
) : ModifierNodeElement<BloodCatcherNode>() {
    override fun create() = BloodCatcherNode(cornerRadius, round, track)

    override fun update(node: BloodCatcherNode) {
        node.cornerRadius = cornerRadius
        node.round = round
        node.track = track
    }

    override fun InspectorInfo.inspectableProperties() {
        name = if (track) "bloodTrack" else "bloodCatcher"
    }
}
