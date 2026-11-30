package dev.relaylyrics.client.studio;

import java.util.List;

/**
 * Ready-to-test procedural typography presets for the Lyrica Studio editor.
 */
public final class StudioScriptExamples {
    public record Example(String name, String script) { }

    public static final Example ORBITAL_CREAM = new Example("Orbital Cream", """
            scene.mode = "3d"
            scene.motion = "orbit"
            scene.motion_radius = 5
            scene.motion_height = 0.48
            scene.motion_speed = 42
            scene.motion_phase = -46
            scene.extrude_depth = 0.13
            scene.side_color = "#6E4A86"
            scene.font_family = "oswald"
            word.text_case = "upper"
            word.outline = true
            word.outline_color = "#31243C"
            word.color = "#F3DFC0"
            if word.index % 2 == 0:
                word.scale = 1.33
                word.position.y = 0.12
            else:
                word.scale = 0.78
                word.position.y = -0.15
            if word.state == "active":
                word.color = "#FCABDE"
            """);

    public static final Example COMET_NOTE = new Example("Comet Note", """
            scene.mode = "2d_fixed"
            scene.motion = "follow"
            scene.motion_radius = 4.5
            scene.motion_height = 0.62
            scene.motion_phase = 22
            scene.font_family = "caveat"
            word.color = "#DBFFF1"
            word.shadow = true
            word.shadow_color = "#15293B"
            word.outline = true
            word.outline_color = "#162B3E"
            if word.index % 2 == 0:
                word.scale = 1.27
                word.rotation.z = -7
            else:
                word.scale = 0.86
                word.rotation.z = 5
            if word.state == "active":
                word.color = "#86EBD1"
            """);

    public static final Example TYPELOCK_POSTER = new Example("TYPELOCK · Poster automático", """
            scene.mode = "2d_fixed"
            scene.distance = 8.0
            scene.font_family = "oswald"
            scene.text_case = "upper"
            word.color = "#F5E9D1"
            word.outline = true
            word.outline_color = "#322824"
            word.outline_width = 0.5
            word.scale = 1.22
            if word.length <= 2:
                word.scale = 0.96
            elif total > 3 and word.length <= 4 and word.index == 1:
                word.scale = 0.54
                word.rotation.z = -90
            if total >= 5 and word.index == floor(total / 2) and word.length >= 5:
                word.scale = 1.65
            if word.index == total - 1:
                word.color = "#F3A37E"
            rows = 3
            if total <= 3:
                rows = 1
            elif total >= 9:
                rows = 4
            auto_layout(words, width=6.8, height=4.7, gap=0.29, align="left", rows=rows)
            """);

    public static final Example CAMERA_FOLLOW = new Example("Camera Follow", """
            scene.motion = "camera_follow"
            scene.mode = "2d_fixed"
            scene.distance = 6
            scene.follow_yaw = true
            scene.follow_pitch = true
            scene.follow_smoothing = 0.05
            scene.see_through = true
            scene.reveal = "full"
            word.color = "#EEE3FF"
            word.outline = true
            word.outline_color = "#281C41"
            word.shadow = true
            if word.state == "active":
                word.color = "#FFB4D8"
                word.glow = 0.15
            on_line_enter(phrase):
                animate(opacity, 0, 1, duration=0.22)
            on_line_exit(phrase):
                animate(opacity, 1, 0, duration=0.28)
            transition(overlap=0.28)
            """);

    public static final Example TIGHT_POSTER = new Example("Cartaz compacto · palavra por palavra", """
            scene.mode = "2d_fixed"
            scene.reveal = "words"
            scene.font_family = "oswald"
            scene.text_case = "upper"
            word.color = "#FFF0D2"
            word.scale = 1.8
            if word.length <= 2:
                word.scale = 0.30
                word.color = "#F29D73"
            compose(words, style="compact", width=7.5, height=4.5, rows=3, align="left", gap=0.015, density=1.4, hero_words=0, negative_space=0)
            on_word_enter(word):
                animate(position.y, 0.08, 0, duration=0.20, blend="additive", easing="easeOutCubic")
                animate(opacity, 0.2, 1, duration=0.16)
            """);

    private static final List<Example> ALL = List.of(
            new Example("Kinetic Hero", """
                    # Palavras longas em destaque + pequenas acima/ao lado
                    if word.length >= 7:
                        word.scale = random(40, 56)
                        word.bold = true
                        word.color = "lavender"
                    else:
                        word.scale = random(16, 22)
                        if next.exists and next.length >= 7:
                            word.position = above(next)
                        elif previous.exists and previous.scale >= 40:
                            word.scale = previous.scale * 0.5
                            word.position = beside(previous, "right")
                            word.rotation = previous.rotation
                    """),
            new Example("Editorial Stack", """
                    # Pilha vertical alinhada à esquerda com destaque por duração
                    word.align = "left"
                    word.spacing = 0.20
                    if word.duration >= 700:
                        word.scale = 34
                        word.bold = true
                        word.color = "gold"
                    else:
                        word.scale = 18
                    if previous.exists:
                        word.position = stack(previous, "down")
                    else:
                        word.position = center()
                    """),
            new Example("Small Block & Satellites", """
                    # Palavra longa centralizada e palavras pequenas em bloco compacto
                    if word.length >= 6:
                        word.priority = 10
                        word.scale = 38
                        word.bold = true
                        word.color = "cyan"
                        word.position = center()
                    elif previous.exists:
                        word.scale = 15
                        word.position = small_block(previous, 4.0)
                    """),
            new Example("3D Depth & Random Layout", """
                    # Profundidade 3D, rotação e escolha determinística de posição válida
                    word.spacing = 0.24
                    if word.index == 0:
                        word.priority = 10
                        word.scale = 36
                        word.bold = true
                        word.position = center()
                        word.rotation = vec(0, -10, 4)
                    else:
                        word.scale = random(18, 26)
                        word.color = choose(["#E879F9", "#38BDF8", "#FACC15"])
                        word.position = random_valid_position(previous, ["above", "below", "left", "right"])
                        word.z = -0.35 * (word.index % 2)
                    """),
            new Example("Wall Aligned", """
                    # Alinha a frase à parede próxima, evita colisões e brilha no escuro
                    word.position = align_to_wall("forward", 0.14)
                    if world.block_at(word.position).has_collision:
                        word.position = avoid_collision(4)
                    if world.light_at(word.position) <= 5:
                        word.glow = true
                        word.color = "cyan"
                    """),
            new Example("Empty Space & Glow", """
                    # Procura espaço vazio em raio de 5 blocos se houver colisão e ilumina no escuro
                    if world.block_at(word.position).has_collision:
                        word.position = world.find_empty_space(radius=5)
                    if world.light_at(word.position) <= 5:
                        word.glow = true
                        word.color = "gold"
                    """),
            new Example("Ambient Light & Weather", """
                    # Adapta cor à chuva/noite, mistura com luz local e encara a câmera
                    word.light_blend = 0.65
                    word.ambient_light = 0.35
                    face_camera()
                    if world.raining:
                        word.color = "#38BDF8"
                    elif world.is_night:
                        word.glow = true
                        word.color = "lavender"
                    else:
                        word.color = "white"
                    """),
            new Example("AE Pop & Bounce", """
                    # Estilo After Effects: entrada com overshoot, pulso ativo e saída suave
                    transition(overlap=0.4)

                    on_enter:
                        animate(scale, 0.2, 1.0, duration=0.45, easing="easeOutBack", stagger=0.06)
                        animate(opacity, 0.0, 1.0, duration=0.25, stagger=0.06)
                        animate(rotation.z, -18, 0, duration=0.45, easing="easeOutCubic", stagger=0.06)

                    on_active:
                        animate(position.y, 0.0, 0.12, duration=0.6, easing="easeInOutSine", repeat=-1, yoyo=true, relative=true)

                    on_exit:
                        animate(position.y, 0, 1.6, duration=0.35, easing="easeInBack", relative=true)
                        animate(opacity, 1.0, 0.0, duration=0.30)
                    """),
            new Example("Char Wave Stagger", """
                    # Onda por caractere individual + sequência de saída
                    on_enter(char):
                        animate(position.y, -0.8, 0.0, duration=0.35, easing="easeOutBounce", stagger=0.035, relative=true)
                        animate(opacity, 0.0, 1.0, duration=0.2, stagger=0.035)
                        animate(color, "#FF77CC", "#7CE8FF", duration=0.45, stagger=0.035)

                    on_exit(char):
                        sequence:
                            animate(scale.y, 1.0, 0.1, duration=0.2, easing="easeInCubic", stagger=0.02)
                            animate(opacity, 1.0, 0.0, duration=0.15)
                    """),
            new Example("Crossfade Transition", """
                    # Transição sobreposta com Cubic Bézier e espaçamento animado
                    transition(overlap=0.45)

                    on_enter:
                        animate(char_spacing, 1.5, 0.0, duration=0.5, easing=bezier(0.16, 1.0, 0.3, 1.0))
                        animate(opacity, 0.0, 1.0, duration=0.35, easing="easeOutQuad")

                    on_exit:
                        animate(position.z, 0.0, -1.5, duration=0.45, easing="easeInExpo", relative=true)
                        animate(opacity, 1.0, 0.0, duration=0.4)
                    """),
            new Example("Expr: Floating", """
                    # Flutuação contínua com wiggle e noise suave
                    word.position.y = base_value + wiggle(0.8, 0.35)
                    word.rotation.z = base_value + sin(time * 1.4 + index * 0.6) * 4.0
                    """),
            new Example("Expr: Breathing", """
                    # Respiração orgânica sincronizada no tempo
                    word.scale = 1.0 + sin(time * 2.5 + index * 0.4) * 0.08
                    word.glow = 0.25 + (sin(time * 2.5) * 0.5 + 0.5) * 0.55
                    """),
            new Example("Expr: Shake", """
                    # Tremor contínuo com wiggle de alta frequência
                    word.position.x = base_value + wiggle(10.0, 0.14)
                    word.position.y = base_value + noise(time * 12.0 + index) * 0.12
                    word.rotation.z = base_value + wiggle(8.0, 5.0)
                    """),
            new Example("Expr: Bounce & Spring", """
                    # Mola na entrada + quique suave por palavra
                    word.scale = spring(stagger(0.06, word.age), 140, 11, 1)
                    word.position.y = base_value + bounce(stagger(0.06, word.age), 0.7, 2.5, 3.5)
                    word.opacity = lerp(0, 1, clamp(word.age * 4.0, 0, 1))
                    """),
            new Example("Expr: Glitch", """
                    # Glitch determinístico usando pulse e seed_random
                    word.position.x = base_value + pulse(time + index * 0.2, 4.0, 0.15) * seed_random(round(time * 8) + index, -0.35, 0.35)
                    word.char_spacing = pulse(time, 3.0, 0.2) * 0.6
                    """),
            new Example("Expr: Music Sync", """
                    # Sincronizado com batida/áudio real (com fallback se indisponível)
                    if has_beat():
                        word.scale = 1.0 + beat(0.0) * 0.25
                        word.glow = 0.2 + beat(0.0) * 0.8
                    elif has_audio():
                        word.scale = 1.0 + audio_intensity(0.0) * 0.3
                        word.glow = audio_intensity(0.0)
                    else:
                        word.scale = 1.0 + pulse(time, 2.0, 0.35) * 0.12
                    """),
            new Example("Sync: Word Rise & Chars", """
                    # Hierarquia Song -> Line -> Word -> Character com stagger por caractere
                    if song.sync_type == "word" or song.has_word_sync:
                        word.animation = "rise"
                        word.direction = "up"
                        for character in word.characters:
                            character.delay = character.index * 0.035
                            character.animation = "scale_in"
                    else:
                        line.animation = "fade_in"
                    """),
            new Example("Sync: Syllable Karaoke", """
                    # Reage ao estado de sincronização (upcoming / active / sung) e distribui caracteres
                    if song.has_syllable_sync or song.sync_type == "word":
                        if word.state == "active":
                            word.glow = true
                            word.scale = 1.25
                            distribute_characters(word, "arc", 0.9)
                        elif word.state == "sung":
                            word.opacity = 0.72
                    """),
            new Example("Sync: Lifecycle Events", """
                    # Eventos on_line_enter, on_word_active e on_line_exit
                    on_line_enter:
                        animate(opacity, 0.0, 1.0, duration=0.25)

                    on_word_active:
                        animate(position.y, 0.0, 0.18, duration=0.3, easing="easeOutBack", relative=true)

                    on_line_exit:
                        animate(opacity, 1.0, 0.0, duration=0.25)
                    """),
            new Example("Overhaul: FLIP", """
                    # Flip 3D por palavra com direção alternada por index e anchor customizado
                    transition(overlap=0.4)
                    direction = 1
                    if index % 2 == 1:
                        direction = -1
                    word.anchor.y = -0.2
                    on_word_enter:
                        keyframes(rotation.y, [[0.0, direction * 90], [0.35, 0]], easing="easeOutBack")
                        animate(opacity, 0.0, 1.0, duration=0.18, delay=-0.06)
                    """),
            new Example("Overhaul: TYPELOCK", """
                    # Tipografia travada em caixa-alta, espaçamento largo e ajuste automático de largura
                    word.text_case = "upper"
                    word.char_spacing = 0.25
                    word.skew_x = -8
                    fit_box(7.5, 2.0)
                    """),
            new Example("Overhaul: PAPERCUT", """
                    # Fundo recortado com sombra, contorno vazado (hollow) e grão de papel
                    word.hollow = true
                    word.outline_color = "#FFFFFF"
                    word.shadow = true
                    add_background("#1A1A2E", 0.22, 0.08)
                    set_grain(0.25)
                    """),
            new Example("Overhaul: Rubber Type", """
                    # Escala elástica (squash & stretch) com antecipação antes do vocal
                    word.layout_mode = "elastic"
                    on_word_enter:
                        animate(scale.x, 1.35, 1.0, duration=0.35, delay=-0.08, easing="easeOutElastic")
                        animate(scale.y, 0.72, 1.0, duration=0.35, delay=-0.08, easing="easeOutElastic")
                    """),
            new Example("Overhaul: Character Stagger", """
                    # Stagger por caractere com delay progressivo
                    for character in word.characters:
                        character.delay = character.index * 0.035
                        character.animation = "scale_in"
                    """),
            new Example("Overhaul: Beat Reactive", """
                    # Pulso sincronizado ao beat e intensidade vocal com fallback explícito
                    on_beat:
                        animate(scale, 1.0, 1.18, duration=0.16, easing="easeOutCubic", blend="multiply")
                    word.glow = clamp(vocal_intensity(0.2) + beat(0.0) * 0.4, 0.0, 1.0)
                    """),
            new Example("Overhaul: Dynamic Reflow", """
                    # Reflow dinâmico (push) evitando colisão quando palavras crescem
                    word.layout_mode = "push"
                    word.scale = 1.0 + sin(time * 2.5 + index) * 0.2
                    """),
            new Example("Overhaul: Stop Motion", """
                    # Duplicador em camadas + wiggle contínuo determinístico
                    add_duplicator(3, 0.10, -0.08, -0.05)
                    word.rotation.z = base_value + wiggle(2.0, 4.0)
                    """),
            new Example("Overhaul: Phrase Transition", """
                    # Transição suave entre frases com overlap e gradiente
                    transition(overlap=0.4)
                    word.gradient_end = "#70D6FF"
                    on_enter:
                        animate(opacity, 0.0, 1.0, duration=0.25, easing="easeOutSine")
                        animate(position.y, -0.25, 0.0, duration=0.3, easing="easeOutCubic")
                    on_exit:
                        animate(opacity, 1.0, 0.0, duration=0.25)
                        animate(position.y, 0.0, 0.25, duration=0.3, relative=true)
                    """),
            new Example("Kinetic Compose + Springs", """
                    param DENSITY = 0.92 range(0.4, 1.2)
                    param GLOW = 0.25 range(0.0, 1.0)
                    scene.mode = "2d_fixed"
                    scene.font_family = "oswald"
                    word.text_case = "upper"
                    word.color = "#F4EFEA"
                    word.shadow = true
                    word.shadow_blur = 0.15
                    word.shadow_opacity = 0.45
                    word.bloom_radius = 0.25
                    word.bloom_intensity = GLOW
                    compose(words, style="kinetic", density=DENSITY, hero_words=1, allow_rotation=true)
                    layer("echo"):
                        color = "#AD9368"
                        hollow = true
                        opacity = 0.35
                        position.z = -0.2
                    on_word_enter(word):
                        spring_to(scale, 1.0, stiffness=180, damping=22)
                        spring_to(rotation.z, 0.0, stiffness=140, damping=18)
                    on_idle(phrase):
                        animate(position.y, -0.04, 0.04, duration=3.0, yoyo=true, repeat=-1, easing="easeInOutSine")
                    on_exit:
                        animate(blur, 0.0, 0.5, duration=0.35)
                        animate(opacity, 1.0, 0.0, duration=0.35)
                    """),
            new Example("Cinematic HUD + Morph", """
                    scene.motion = "camera_follow"
                    scene.mode = "2d_fixed"
                    scene.distance = 6.0
                    scene.follow_yaw = true
                    scene.follow_pitch = true
                    scene.follow_smoothing = 0.12
                    scene.screen_anchor = vec(0.5, 0.35)
                    scene.parallax = 0.15
                    scene.constant_screen_size = true
                    scene.camera_deadzone = 5.0
                    transition(style="morph", duration=0.4, preserve_matching_words=true)
                    word.glow = envelope(bass(0.0), attack=0.04, release=0.35)
                    """),
            ORBITAL_CREAM, COMET_NOTE, TYPELOCK_POSTER, CAMERA_FOLLOW, TIGHT_POSTER
    );

    private StudioScriptExamples() { }

    public static List<Example> all() {
        return ALL;
    }

    public static Example at(int index) {
        return ALL.get(Math.floorMod(index, ALL.size()));
    }
}
