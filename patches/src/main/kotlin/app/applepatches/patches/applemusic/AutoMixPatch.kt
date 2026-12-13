package app.applepatches.patches.applemusic

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter

private const val AUTOMIX_CONTROLLER = "Lapp/applepatches/extension/applemusic/automix/AutoMixController;"
private const val AUTOMIX_SETTINGS = "Lapp/applepatches/extension/applemusic/automix/AutoMixSettings;"
private const val AUTOMIX_DSP = "Lapp/applepatches/extension/applemusic/automix/AutoMixSpectralDsp;"
private const val AUTOMIX_PROCESSOR = "Lapp/applepatches/extension/applemusic/automix/AutoMixAudioProcessor;"
private const val FADE_CONTROL = "Lcom/apple/android/music/playback/player/PlayerAudioFadeControl;"
private const val MEDIA_ITEM = "Lcom/apple/android/music/playback/model/PlayerMediaItem;"
private const val PERIOD_HOLDER = "Lcom/google/android/exoplayer2/MediaPeriodHolder;"

private const val SV_AUDIO_RENDERER = "Lcom/apple/android/music/playback/renderer/SVAudioRendererV2;"
private const val SV_MEDIACODEC_RENDERER = "Lcom/apple/android/music/playback/renderer/SVMediaCodecAudioRenderer;"
private const val AUTOMIX_DEFAULT_AUDIO_SINK = "Lcom/google/android/exoplayer2/audio/DefaultAudioSink;"
private const val BASE_AUDIO_PROCESSOR = "Lcom/google/android/exoplayer2/audio/BaseAudioProcessor;"
private const val AUDIO_PROCESSOR_ARRAY = "[Lcom/google/android/exoplayer2/audio/AudioProcessor;"
private const val EXO_AUDIO_FORMAT = "Lcom/google/android/exoplayer2/audio/AudioProcessor\$AudioFormat;"
private const val BYTE_BUFFER = "Ljava/nio/ByteBuffer;"

private object AutoMixAppOnCreate : Fingerprint(
    definingClass = "Lcom/apple/android/music/AppleMusicApplication;",
    name = "onCreate",
    parameters = emptyList(),
    returnType = "V",
)

private object AutoMixSettingsCreated : Fingerprint(
    definingClass = "Lcom/apple/android/music/settings2/fragment/SettingsFragment;",
    name = "onCreate",
    parameters = listOf("Landroid/os/Bundle;"),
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

private object AutoMixSvProcessors : Fingerprint(
    definingClass = SV_AUDIO_RENDERER,
    name = "createAudioProcessors",
    parameters = emptyList(),
    returnType = AUDIO_PROCESSOR_ARRAY,
)

private object AutoMixMediaCodecInit : Fingerprint(
    definingClass = SV_MEDIACODEC_RENDERER,
    name = "<init>",
    parameters = listOf(
        "Landroid/content/Context;",
        "Lcom/google/android/exoplayer2/mediacodec/MediaCodecSelector;",
        "Landroid/os/Handler;",
        "Lcom/google/android/exoplayer2/audio/AudioRendererEventListener;",
        "Lcom/google/android/exoplayer2/appleextersion/DecryptoProxyWrapper;",
        "Lcom/google/android/exoplayer2/drm/appledrm/DrmManager;",
        "Lcom/google/android/exoplayer2/audio/AudioCapabilities;",
        "Z",
        AUDIO_PROCESSOR_ARRAY,
    ),
    returnType = "V",
)

private object AutoMixSinkInit : Fingerprint(
    definingClass = AUTOMIX_DEFAULT_AUDIO_SINK,
    name = "<init>",
    parameters = listOf(
        "Lcom/google/android/exoplayer2/audio/AudioCapabilities;",
        AUDIO_PROCESSOR_ARRAY,
        "Z",
        "Z",
    ),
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
    description = "Adds unified Mixing settings (Crossfade + Hybrid ML/DSP AutoMix) under Settings > Audio with BPM/bar alignment, transition scoring, and real-time bass-swap & vocal-ducking DSP.",
    default = false,
) {
    dependsOn(autoMixResources, appleMusicLibraryBindings, appleMusicSettingsPatch)
    compatibleWith(appleMusicCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        enableSettingsEntry("autoMix")
        // 1. Capture application context on startup.
        AutoMixAppOnCreate.method.addInstruction(
            0,
            "invoke-static/range {p0 .. p0}, $AUTOMIX_CONTROLLER->initialize(Landroid/content/Context;)V",
        )

        // 2. Replace Crossfade with unified Mixing settings entry under Settings > Audio.
        val getActivity = mutableClassDefBy("Lcom/apple/android/music/common/BaseActivityFragment;").methods.single {
            it.name == "getActivity" && it.parameterTypes.isEmpty() && it.returnType == "Landroid/app/Activity;"
        }
        val created = AutoMixSettingsCreated.method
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

        // 3. Bind AutoMixAudioProcessor to ExoPlayer's BaseAudioProcessor & attach to both audio renderers.
        mutableClassDefBy(AUTOMIX_PROCESSOR).bindAutoMixProcessor()

        val svCreate = AutoMixSvProcessors.method
        val svNativeName = "applepatchesAutoMixNativeAudioProcessors"
        svCreate.name = svNativeName
        AutoMixSvProcessors.classDef.addAutoMixMethod(
            name = "createAudioProcessors",
            parameters = emptyList(),
            returnType = AUDIO_PROCESSOR_ARRAY,
            registers = 2,
            accessFlags = svCreate.accessFlags,
            body = """
                invoke-direct {p0}, $SV_AUDIO_RENDERER->$svNativeName()$AUDIO_PROCESSOR_ARRAY
                move-result-object v0
                invoke-static {v0, p0}, $AUTOMIX_PROCESSOR->appendTo(${AUDIO_PROCESSOR_ARRAY}Ljava/lang/Object;)$AUDIO_PROCESSOR_ARRAY
                move-result-object v0
                return-object v0
            """,
        )

        val mediaCodecInit = AutoMixMediaCodecInit.method
        val castIndex = mediaCodecInit.instructions.indexOfFirst { instruction ->
            instruction.opcode == Opcode.CHECK_CAST &&
                ((instruction as? ReferenceInstruction)?.reference as? TypeReference)?.type == AUDIO_PROCESSOR_ARRAY
        }
        check(castIndex >= 0) { "Missing AudioProcessor[] cast in SVMediaCodecAudioRenderer.<init>." }
        val processorArrayReg = (mediaCodecInit.getInstruction(castIndex) as OneRegisterInstruction).registerA
        val superInitIndex = mediaCodecInit.instructions.indexOfFirst { instruction ->
            val ref = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            ref?.definingClass == "Lcom/google/android/exoplayer2/audio/MediaCodecAudioRenderer;" && ref.name == "<init>"
        }
        check(superInitIndex > castIndex) { "Missing super.<init> in SVMediaCodecAudioRenderer.<init>." }
        mediaCodecInit.addInstructions(
            superInitIndex + 1,
            """
                invoke-static {v$processorArrayReg, p0}, $AUTOMIX_PROCESSOR->bindArrayToRenderer(${AUDIO_PROCESSOR_ARRAY}Ljava/lang/Object;)V
            """,
        )
        mediaCodecInit.addInstructions(
            castIndex + 1,
            """
                invoke-static {v$processorArrayReg}, $AUTOMIX_PROCESSOR->appendOnly($AUDIO_PROCESSOR_ARRAY)$AUDIO_PROCESSOR_ARRAY
                move-result-object v$processorArrayReg
            """,
        )

        val sinkConstructor = AutoMixSinkInit.method
        val sinkImplementation = checkNotNull(sinkConstructor.implementation)
        val sinkReturn = sinkImplementation.instructions.last()
        check(sinkImplementation.registerCount >= 6 && sinkReturn.opcode == Opcode.RETURN_VOID)
        sinkConstructor.addInstructionsWithLabels(
            sinkImplementation.instructions.lastIndex,
            """
                if-eqz p3, :automix_sink_done
                iget-object v0, p0, $AUTOMIX_DEFAULT_AUDIO_SINK->toFloatPcmAvailableAudioProcessors:$AUDIO_PROCESSOR_ARRAY
                invoke-static {v0, p2}, $AUTOMIX_PROCESSOR->appendForFloatChain($AUDIO_PROCESSOR_ARRAY$AUDIO_PROCESSOR_ARRAY)$AUDIO_PROCESSOR_ARRAY
                move-result-object v0
                iput-object v0, p0, $AUTOMIX_DEFAULT_AUDIO_SINK->toFloatPcmAvailableAudioProcessors:$AUDIO_PROCESSOR_ARRAY
            """,
            ExternalLabel("automix_sink_done", sinkReturn),
        )

        // 4. Prepare BPM, key/energy/loudness score, and beat/bar plan when Apple Music computes a transition.
        SetComposerTransition.method.addInstruction(
            0,
            "invoke-static/range {p0 .. p2}, $AUTOMIX_CONTROLLER->onTransitionPrepared(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V",
        )

        // 5. Quantize crossfade start to the outgoing bar/beat grid when enabled.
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

        // 6. Drive spectral separation DSP + beat-locked tempo ramping during crossfade.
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

        // 7. Clear DSP state & restore 1.0x speed on both renderers when the transition ends or resets.
        ResetFadeControl.method.addInstruction(
            0,
            "invoke-static/range {p0 .. p0}, $AUTOMIX_CONTROLLER->onReset(Ljava/lang/Object;)V",
        )
    }
}

private fun MutableClass.bindAutoMixProcessor() {
    setSuperClass(BASE_AUDIO_PROCESSOR)
    methods.single { it.name == "<init>" }.replaceInstruction(
        0,
        "invoke-direct {p0}, $BASE_AUDIO_PROCESSOR-><init>()V",
    )

    addAutoMixMethod(
        name = "appendOnly",
        parameters = listOf(AUDIO_PROCESSOR_ARRAY),
        returnType = AUDIO_PROCESSOR_ARRAY,
        registers = 5,
        accessFlags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
        body = """
            if-nez p0, :non_null
            const/4 v0, 0x0
            new-array v0, v0, $AUDIO_PROCESSOR_ARRAY
            move-object p0, v0
            :non_null
            array-length v0, p0
            const/4 v1, 0x0
            :scan
            if-ge v1, v0, :append
            aget-object v2, p0, v1
            instance-of v3, v2, $AUTOMIX_PROCESSOR
            if-eqz v3, :next
            return-object p0
            :next
            add-int/lit8 v1, v1, 0x1
            goto :scan
            :append
            add-int/lit8 v1, v0, 0x1
            invoke-static {p0, v1}, Ljava/util/Arrays;->copyOf([Ljava/lang/Object;I)[Ljava/lang/Object;
            move-result-object v1
            check-cast v1, $AUDIO_PROCESSOR_ARRAY
            new-instance v2, $AUTOMIX_PROCESSOR
            invoke-direct {v2}, $AUTOMIX_PROCESSOR-><init>()V
            aput-object v2, v1, v0
            return-object v1
        """,
    )

    addAutoMixMethod(
        name = "bindArrayToRenderer",
        parameters = listOf(AUDIO_PROCESSOR_ARRAY, "Ljava/lang/Object;"),
        returnType = "V",
        registers = 6,
        accessFlags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
        body = """
            if-eqz p0, :done
            if-eqz p1, :done
            array-length v0, p0
            const/4 v1, 0x0
            :loop
            if-ge v1, v0, :done
            aget-object v2, p0, v1
            instance-of v3, v2, $AUTOMIX_PROCESSOR
            if-eqz v3, :next
            invoke-static {v2, p1}, $AUTOMIX_DSP->bindProcessorToRenderer(Ljava/lang/Object;Ljava/lang/Object;)V
            :next
            add-int/lit8 v1, v1, 0x1
            goto :loop
            :done
            return-void
        """,
    )

    addAutoMixMethod(
        name = "appendTo",
        parameters = listOf(AUDIO_PROCESSOR_ARRAY, "Ljava/lang/Object;"),
        returnType = AUDIO_PROCESSOR_ARRAY,
        registers = 7,
        accessFlags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
        body = """
            if-nez p0, :non_null
            const/4 v0, 0x0
            new-array v0, v0, $AUDIO_PROCESSOR_ARRAY
            move-object p0, v0
            :non_null
            array-length v0, p0
            const/4 v1, 0x0
            :scan
            if-ge v1, v0, :append
            aget-object v2, p0, v1
            instance-of v3, v2, $AUTOMIX_PROCESSOR
            if-eqz v3, :next
            invoke-static {v2, p1}, $AUTOMIX_DSP->bindProcessorToRenderer(Ljava/lang/Object;Ljava/lang/Object;)V
            return-object p0
            :next
            add-int/lit8 v1, v1, 0x1
            goto :scan
            :append
            add-int/lit8 v1, v0, 0x1
            invoke-static {p0, v1}, Ljava/util/Arrays;->copyOf([Ljava/lang/Object;I)[Ljava/lang/Object;
            move-result-object v1
            check-cast v1, $AUDIO_PROCESSOR_ARRAY
            new-instance v2, $AUTOMIX_PROCESSOR
            invoke-direct {v2}, $AUTOMIX_PROCESSOR-><init>()V
            invoke-static {v2, p1}, $AUTOMIX_DSP->bindProcessorToRenderer(Ljava/lang/Object;Ljava/lang/Object;)V
            aput-object v2, v1, v0
            return-object v1
        """,
    )

    addAutoMixMethod(
        name = "appendForFloatChain",
        parameters = listOf(AUDIO_PROCESSOR_ARRAY, AUDIO_PROCESSOR_ARRAY),
        returnType = AUDIO_PROCESSOR_ARRAY,
        registers = 6,
        accessFlags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
        body = """
            if-eqz p1, :done
            array-length v0, p1
            const/4 v1, 0x0
            :loop
            if-ge v1, v0, :done
            aget-object v2, p1, v1
            instance-of v3, v2, $AUTOMIX_PROCESSOR
            if-eqz v3, :next
            invoke-static {v2}, $AUTOMIX_DSP->getRendererForProcessor(Ljava/lang/Object;)Ljava/lang/Object;
            move-result-object v2
            if-eqz v2, :done
            invoke-static {p0, v2}, $AUTOMIX_PROCESSOR->appendTo(${AUDIO_PROCESSOR_ARRAY}Ljava/lang/Object;)$AUDIO_PROCESSOR_ARRAY
            move-result-object p0
            return-object p0
            :next
            add-int/lit8 v1, v1, 0x1
            goto :loop
            :done
            return-object p0
        """,
    )

    addAutoMixMethod(
        name = "onConfigure",
        parameters = listOf(EXO_AUDIO_FORMAT),
        returnType = EXO_AUDIO_FORMAT,
        registers = 5,
        accessFlags = AccessFlags.PROTECTED.value,
        body = """
            iget v0, p1, $EXO_AUDIO_FORMAT->sampleRate:I
            iget v1, p1, $EXO_AUDIO_FORMAT->channelCount:I
            iget v2, p1, $EXO_AUDIO_FORMAT->encoding:I
            invoke-static {v0, v1, v2}, $AUTOMIX_DSP->isSupportedFormat(III)Z
            move-result v0
            if-eqz v0, :unsupported
            return-object p1
            :unsupported
            sget-object v0, $EXO_AUDIO_FORMAT->NOT_SET:$EXO_AUDIO_FORMAT
            return-object v0
        """,
    )

    addAutoMixMethod(
        name = "queueInput",
        parameters = listOf(BYTE_BUFFER),
        returnType = "V",
        registers = 6,
        body = """
            iget-object v0, p0, $BASE_AUDIO_PROCESSOR->inputAudioFormat:$EXO_AUDIO_FORMAT
            iget v1, v0, $EXO_AUDIO_FORMAT->sampleRate:I
            iget v2, v0, $EXO_AUDIO_FORMAT->channelCount:I
            iget v3, v0, $EXO_AUDIO_FORMAT->encoding:I
            invoke-static {p0, p1, v1, v2, v3}, $AUTOMIX_DSP->processInput(Ljava/lang/Object;${BYTE_BUFFER}III)$BYTE_BUFFER
            move-result-object v0
            if-nez v0, :write
            move-object v0, p1
            :write
            invoke-virtual {v0}, Ljava/nio/Buffer;->remaining()I
            move-result v1
            if-eqz v1, :done
            invoke-virtual {p0, v1}, $BASE_AUDIO_PROCESSOR->replaceOutputBuffer(I)$BYTE_BUFFER
            move-result-object v2
            invoke-virtual {v2, v0}, $BYTE_BUFFER->put($BYTE_BUFFER)$BYTE_BUFFER
            invoke-virtual {v2}, Ljava/nio/Buffer;->flip()Ljava/nio/Buffer;
            :done
            return-void
        """,
    )

    addAutoMixMethod(
        name = "onFlush",
        parameters = emptyList(),
        returnType = "V",
        registers = 1,
        accessFlags = AccessFlags.PROTECTED.value,
        body = """
            invoke-static {p0}, $AUTOMIX_DSP->onFlush(Ljava/lang/Object;)V
            return-void
        """,
    )

    addAutoMixMethod(
        name = "onReset",
        parameters = emptyList(),
        returnType = "V",
        registers = 1,
        accessFlags = AccessFlags.PROTECTED.value,
        body = """
            invoke-static {p0}, $AUTOMIX_DSP->onReset(Ljava/lang/Object;)V
            return-void
        """,
    )
}

private fun MutableClass.addAutoMixMethod(
    name: String,
    parameters: List<String>,
    returnType: String,
    registers: Int,
    accessFlags: Int = AccessFlags.PUBLIC.value,
    body: String,
) {
    val method = ImmutableMethod(
        type,
        name,
        parameters.map { ImmutableMethodParameter(it, null, null) },
        returnType,
        accessFlags,
        null,
        null,
        MutableMethodImplementation(registers),
    ).toMutable()
    method.addInstructionsWithLabels(0, body)
    methods.add(method)
}
