package app.applepatches.patches.applemusic

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val AUTOMIX_CONTROLLER = "Lapp/applepatches/extension/applemusic/automix/AutoMixController;"
private const val AUTOMIX_SETTINGS = "Lapp/applepatches/extension/applemusic/automix/AutoMixSettings;"
private const val FADE_CONTROL = "Lcom/apple/android/music/playback/player/PlayerAudioFadeControl;"
private const val MEDIA_ITEM = "Lcom/apple/android/music/playback/model/PlayerMediaItem;"
private const val PERIOD_HOLDER = "Lcom/google/android/exoplayer2/MediaPeriodHolder;"

private object AutoMixAppOnCreate : Fingerprint(
    definingClass = "Lcom/apple/android/music/AppleMusicApplication;",
    name = "onCreate",
    parameters = emptyList(),
    returnType = "V",
)

private object AutoMixAudioSettings : Fingerprint(
    definingClass = "Lcom/apple/android/music/settings2/model/SettingsViewModel;",
    name = "getAudioCategory",
    returnType = "Lcom/apple/android/music/settings2/model/b\$a;",
)

private object SetComposerTransition : Fingerprint(
    definingClass = FADE_CONTROL,
    name = "setComposerTransition",
    parameters = listOf(MEDIA_ITEM, MEDIA_ITEM),
    returnType = "Z",
)

private object MaybeStartCrossFading : Fingerprint(
    definingClass = FADE_CONTROL,
    name = "maybeStartCrossFading",
    parameters = listOf(PERIOD_HOLDER, PERIOD_HOLDER, "J"),
    returnType = "Z",
)

private object DoCrossFade : Fingerprint(
    definingClass = FADE_CONTROL,
    name = "doCrossFade",
    parameters = listOf(PERIOD_HOLDER, PERIOD_HOLDER, "J"),
    returnType = "V",
)

private object ResetFadeControl : Fingerprint(
    definingClass = FADE_CONTROL,
    name = "reset",
    parameters = emptyList(),
    returnType = "V",
)

private val autoMixResources = resourcePatch {
    execute {
        listOf("values", "values-ja").forEach { directory ->
            checkNotNull(
                SetComposerTransition::class.java.getResourceAsStream(
                    "/applemusic/automix/$directory/applepatches_automix.xml",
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
val autoMixPatch = bytecodePatch(
    name = "AutoMix (BPM beat matching)",
    description = "Adds real BPM beat-matched transitions using Apple Music's server-side BPM and beat grid analysis with real-time pitch-preserving tempo ramping across crossfade renderers. Configure under Settings > Audio.",
    default = false,
) {
    dependsOn(autoMixResources, appleMusicLibraryBindings)
    compatibleWith(appleMusicCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        // 1. Capture application context on startup.
        AutoMixAppOnCreate.method.addInstruction(
            0,
            "invoke-static/range {p0 .. p0}, $AUTOMIX_CONTROLLER->initialize(Landroid/content/Context;)V",
        )

        // 2. Add AutoMix entry to Settings > Audio.
        val getActivity = mutableClassDefBy("Lcom/apple/android/music/common/BaseActivityFragment;").methods.single {
            it.name == "getActivity" && it.parameterTypes.isEmpty() && it.returnType == "Landroid/app/Activity;"
        }
        val created = LibrarySettingsCreated.method
        check(created.implementation!!.registerCount > created.parameterTypes.size + 1)
        created.addInstructions(
            0,
            """
                invoke-virtual/range {p0 .. p0}, $getActivity
                move-result-object v0
                invoke-static {v0}, $AUTOMIX_SETTINGS->attach(Landroid/app/Activity;)V
            """,
        )
        val audio = AutoMixAudioSettings.method
        val category = audio.instructions.indices.single { i ->
            val call = (audio.instructions[i] as? ReferenceInstruction)?.reference as? MethodReference
            call?.definingClass == audio.returnType && call.name == "<init>" &&
                call.parameterTypes == listOf("Ljava/lang/String;", "Ljava/util/List;", "Ljava/lang/CharSequence;", "I")
        }
        val rows = (audio.instructions[category] as FiveRegisterInstruction).registerE
        audio.addInstructions(
            category,
            """
                invoke-static/range {v$rows .. v$rows}, $AUTOMIX_SETTINGS->withPreference(Ljava/util/List;)Ljava/util/List;
                move-result-object v$rows
            """,
        )

        // 3. Prepare BPM & beat-grid plan when Apple Music computes a transition.
        SetComposerTransition.method.addInstruction(
            0,
            "invoke-static/range {p0 .. p2}, $AUTOMIX_CONTROLLER->onTransitionPrepared(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V",
        )

        // 4. Quantize crossfade start to the outgoing beat grid when enabled.
        val maybeStart = MaybeStartCrossFading.method
        maybeStart.addInstructionsWithLabels(
            0,
            """
                invoke-static/range {p0 .. p4}, $AUTOMIX_CONTROLLER->shouldDeferStartForBeat(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;J)Z
                move-result v0
                if-eqz v0, :proceed
                const/4 v0, 0
                return v0
            """,
            ExternalLabel("proceed", maybeStart.getInstruction(0)),
        )

        // 5. Ramp outgoing and incoming renderer playback speeds in beat-locked sync during crossfade.
        val doFade = DoCrossFade.method
        doFade.instructions.withIndex()
            .filter { it.value.opcode == Opcode.RETURN_VOID }
            .reversed()
            .forEach { (idx, _) ->
                doFade.addInstruction(
                    idx,
                    "invoke-static/range {p0 .. p4}, $AUTOMIX_CONTROLLER->onCrossFadeTick(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;J)V",
                )
            }

        // 6. Restore 1.0x speed on both renderers when the transition ends or resets.
        ResetFadeControl.method.addInstruction(
            0,
            "invoke-static/range {p0 .. p0}, $AUTOMIX_CONTROLLER->onReset(Ljava/lang/Object;)V",
        )
    }
}
