package app.applepatches.patches.applemusic

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val DISCORD_CONTROLLER = "Lapp/applepatches/extension/applemusic/discord/DiscordRpcController;"

private object DiscordAppOnCreate : Fingerprint(
    definingClass = "Lcom/apple/android/music/AppleMusicApplication;",
    name = "onCreate",
    parameters = emptyList(),
    returnType = "V",
)

private val discordRpcResources = resourcePatch {
    execute {
        listOf("values", "values-ja").forEach { directory ->
            checkNotNull(
                LibrarySettingsCreated::class.java.getResourceAsStream(
                    "/applemusic/discord/$directory/applepatches_discord_rpc.xml",
                ),
            ).use { input ->
                document(input).use { translations ->
                    document("res/$directory/strings.xml").use { destination ->
                        val entries = translations.getElementsByTagName("string")
                        for (index in 0 until entries.length) {
                            destination.documentElement.appendChild(
                                destination.importNode(entries.item(index), true),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Suppress("unused")
val discordRpcPatch = bytecodePatch(
    name = "Discord Rich Presence",
    description = "Shows what you're listening to on Discord with an in-app Discord login and configurable artwork, progress bar, album name, pause behavior, and Apple Music link button.",
    default = false,
) {
    dependsOn(discordRpcResources)
    compatibleWith(appleMusicCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        // 1. Capture application context on startup.
        DiscordAppOnCreate.method.addInstruction(
            0,
            "invoke-static/range {p0 .. p0}, $DISCORD_CONTROLLER->initialize(Landroid/content/Context;)V",
        )

        // 2. Add Discord Rich Presence entry to Apple Music Settings.
        LibrarySettingsCreated.method.addInstruction(
            0,
            "invoke-static/range {p0 .. p0}, $DISCORD_CONTROLLER->attachSettings(Ljava/lang/Object;)V",
        )
        LibrarySettingsItems.method.apply {
            checkNotNull(implementation).instructions.withIndex()
                .filter { it.value.opcode == Opcode.RETURN_OBJECT }.reversed().forEach { (index, instruction) ->
                    val register = (instruction as OneRegisterInstruction).registerA
                    addInstructions(
                        index,
                        """
                            invoke-static/range {v$register .. v$register}, $DISCORD_CONTROLLER->withSettings(Ljava/util/List;)Ljava/util/List;
                            move-result-object v$register
                        """,
                    )
                }
        }

        // 3. Observe MediaSession.setMetadata and MediaSession.setPlaybackState across all classes (including MediaSessionCompat).
        var metadataHooks = 0
        var stateHooks = 0
        classDefForEach { classDef ->
            classDef.methods.forEach { method ->
                val impl = method.implementation ?: return@forEach
                val targets = impl.instructions.withIndex().mapNotNull { (idx, insn) ->
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: return@mapNotNull null
                    if (ref.definingClass != "Landroid/media/session/MediaSession;") return@mapNotNull null
                    val hookMethod = when {
                        ref.name == "setMetadata" && ref.parameterTypes == listOf("Landroid/media/MediaMetadata;") -> "onMetadata"
                        ref.name == "setPlaybackState" && ref.parameterTypes == listOf("Landroid/media/session/PlaybackState;") -> "onPlaybackState"
                        else -> null
                    } ?: return@mapNotNull null
                    val fiveReg = insn as? FiveRegisterInstruction ?: return@mapNotNull null
                    Triple(idx, fiveReg.registerD, hookMethod)
                }
                if (targets.isEmpty()) return@forEach
                val mutableMethod = mutableClassDefBy(classDef.type).methods.first {
                    it.name == method.name && it.parameterTypes == method.parameterTypes && it.returnType == method.returnType
                }
                targets.asReversed().forEach { (idx, argReg, hookMethod) ->
                    mutableMethod.addInstruction(
                        idx,
                        "invoke-static/range {v$argReg .. v$argReg}, $DISCORD_CONTROLLER->$hookMethod(Ljava/lang/Object;)V",
                    )
                    if (hookMethod == "onMetadata") metadataHooks++ else stateHooks++
                }
            }
        }
        check(metadataHooks > 0 && stateHooks > 0) {
            "Expected MediaSession setMetadata/setPlaybackState call sites (found metadata=$metadataHooks, state=$stateHooks)"
        }
    }
}
