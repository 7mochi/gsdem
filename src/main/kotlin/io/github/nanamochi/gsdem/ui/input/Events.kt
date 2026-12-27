package io.github.nanamochi.gsdem.ui.input

import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.InputEvent
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener

internal inline fun <T : Actor> T.onClick(crossinline listener: T.() -> Unit): ClickListener {
    val clickListener =
        object : ClickListener() {
            override fun clicked(
                event: InputEvent?,
                x: Float,
                y: Float,
            ) = listener()
        }
    addListener(clickListener)
    return clickListener
}

internal inline fun <T : Actor> T.onChange(crossinline listener: T.() -> Unit): ChangeListener {
    val changeListener =
        object : ChangeListener() {
            override fun changed(
                event: ChangeEvent?,
                actor: Actor?,
            ) = listener()
        }
    addListener(changeListener)
    return changeListener
}
