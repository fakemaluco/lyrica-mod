package dev.relaylyrics.client.ui;

import dev.relaylyrics.client.studio.StudioCodeModel;
import dev.relaylyrics.client.ClientPreferences;
import dev.relaylyrics.client.SungTextColor;
import dev.relaylyrics.client.SungTextColor.Mode;
import dev.relaylyrics.client.SungTextColor.Scope;
import dev.relaylyrics.client.GoogleFontManager;
import dev.relaylyrics.client.LyricsSettingsCatalog;
import dev.relaylyrics.client.LyricsSettingsCatalog.Category;
import dev.relaylyrics.client.ProfileReporter;
import dev.relaylyrics.client.PresencePlatform;
import dev.relaylyrics.client.studio.StudioCommunity;
import dev.relaylyrics.client.rhythm.OsuBeatmaps;
import dev.relaylyrics.client.rhythm.RhythmFiles;
import dev.relaylyrics.client.rhythm.MusicRhythm;
import dev.relaylyrics.client.LyricsSettingsCatalog.Entry;
import dev.relaylyrics.client.LyricsSettingsCatalog.Kind;
import dev.relaylyrics.client.MusicSource;
import dev.relaylyrics.client.RelayLyricsClient;
import dev.relaylyrics.client.music.MusicService;
import dev.relaylyrics.client.music.WindowsBridgeInstaller;
import dev.relaylyrics.client.music.PlatformTextures;
import dev.relaylyrics.client.music.ResponsiveLyricsLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import com.mojang.blaze3d.platform.InputConstants;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/** In-game Lyrica settings and navigation. */
public final class LyricsConfigScreen extends FanDroidScreenBase implements LyricsSettingsCatalog.Actions {
    private static final Identifier UI_FONT = Identifier.fromNamespaceAndPath("relaylyrics", "settings");
    private static final Identifier UI_BOLD = Identifier.fromNamespaceAndPath("relaylyrics", "settings_semibold");
    private static final Identifier UI_COMPACT = Identifier.fromNamespaceAndPath("relaylyrics", "settings_compact");
    private static final Identifier UI_COMPACT_BOLD = Identifier.fromNamespaceAndPath("relaylyrics", "settings_compact_semibold");
    private static final int INK = 0xFFF4F4F5, MUTED = 0xFFA1A1AB, TERTIARY = 0xFF868692;
    private static final int FIELD = 0xFF19191E, DEEP = 0xFF111114, HAIRLINE = 0xFF25252A;
    private final Screen parent;
    private final ClientPreferences preferences;
    private final LyricsSettingsCatalog catalog;
    private final List<Row> rows = new ArrayList<>();
    private final java.util.Map<String, Row> rowViews = new LinkedHashMap<>();
    private final java.util.Map<AbstractWidget, Row> rowOwners = new java.util.IdentityHashMap<>();
    private final SettingsListMotion listMotion = new SettingsListMotion();
    private final List<PanelButton> navigation = new ArrayList<>();
    private static final Identifier NAV_LOGO = Identifier.fromNamespaceAndPath("relaylyrics", "textures/gui/lyrica-nav.png");
    private static final int RAIL = 0xFF0A0A0D, PANEL = 0xE215151A;
    private static final int CARD = 0xD81B1B22, CARD_BORDER = 0x1AFFFFFF, CARD_DIVIDER = 0x14FFFFFF, ROW_HOVER = 0xFF21212A;
    private static final int BTN_IDLE = 0xFF1E1E26, BTN_HOVER = 0xFF282833, BTN_BORDER = 0x22FFFFFF, BTN_BORDER_HOVER = 0x44FFFFFF;
    private static final int ACCENT = 0xFF8B7CF6, ACCENT_HOVER = 0xFF9B8DF9, ACCENT_SOFT = 0xFF261F3F, ACCENT_LIGHT = 0xFFC4B5FD;
    private static final int FOCUS_RING = 0xB3B7A5FF;
    private static final int PILL_ACTIVE = ACCENT, PILL_ACTIVE_OUTLINE = 0x48C4B5FD, PILL_ACTIVE_INK = 0xFFFFFFFF;
    private static final int PILL_HOVER = 0xFF1E1A2D, PILL_HOVER_OUTLINE = 0x268B7CF6;
    private static final long REOPEN_MEMORY_NANOS = 5_000_000_000L;
    private static Category lastCategory;
    private static int lastScroll;
    private static long lastClosedNanos;
    private int pendingRestoreScroll = -1;
    private boolean swappingSide, worldStudioTab;
    private PanelButton worldTabGeneral, worldTabStudio;
    private java.util.UUID communityOwner;
    private StudioCommunity.Page communityPage;
    private int communityOffset, communityIndex;
    private boolean communityLoading;
    private java.util.UUID communityApplying;
    private java.util.UUID communityAppliedCode;
    private java.util.UUID communityErrorCode;
    private long communityPageChangedNanos, communityApplyStartedNanos, communityAppliedNanos, communityErrorNanos, communityLastFrameNanos;
    private final java.util.Map<java.util.UUID, Double> communityHover = new java.util.HashMap<>();
    private String communityPageLabel = "";
    private int communityPageLabelLeft, communityPageLabelRight, communityPageFooterY;
    private String communityNotice = "";
    private final List<CommunityTile> communityTiles = new ArrayList<>();
    private final java.util.Map<java.util.UUID, dev.relaylyrics.client.music.CoverArtTexture> communityAvatars = new java.util.HashMap<>();

    private void clearCommunityAvatars() {
        communityAvatars.values().forEach(dev.relaylyrics.client.music.CoverArtTexture::close);
        communityAvatars.clear();
    }
    private record CommunityTile(StudioCommunity.Card card, int x, int y, int width, int height) { }
    private final dev.relaylyrics.client.studio.StudioScriptBuffer studioBuffer = new dev.relaylyrics.client.studio.StudioScriptBuffer();
    private boolean studioBufferLoaded, studioEditorFocused;

    private static final int STUDIO_LINE_HEIGHT = 12;
    private static final int STUDIO_GUTTER = 28;
    private static final int STUDIO_SWATCH_WIDTH = 10;
    private static final int STUDIO_SUGGESTION_HEIGHT = 13;
    private static final Identifier STUDIO_CODE_FONT = Identifier.fromNamespaceAndPath("minecraft", "uniform");
    private String studioStyledDraft;
    private java.util.List<java.util.List<StudioCodeModel.Span>> studioStyledLines = java.util.List.of();
    private int studioScrollX, studioLastCaret = -1;
    private String studioSuggestionDraft;
    private int studioSuggestionCaret = -1, studioSuggestionIndex;
    private java.util.List<StudioCodeModel.Suggestion> studioSuggestions = java.util.List.of();
    private int studioMenuX, studioMenuY, studioMenuW, studioMenuRows, studioMenuFirst;
    private int studioBoxX, studioBoxY, studioBoxW, studioBoxH, studioCardTop;
    private PanelButton studioApplyButton, studioExampleButton, studioResetButton, studioCurveToggleButton;
    private PanelButton studioPresetButton, studioInsertBezierButton, studioPlayButton;
    private boolean studioCurveMode;
    private double bezierX1 = 0.22, bezierY1 = 1.0, bezierX2 = 0.36, bezierY2 = 1.0;
    private int curvePresetIdx, activeCurveHandle;
    private boolean previewPlaying = true;
    private double previewTimeSec;
    private long previewLastMs = System.currentTimeMillis();
    private int curveGraphX, curveGraphY, curveGraphW, curveGraphH;
    private int timelineBarX, timelineBarY, timelineBarW, timelineBarH;
    private int studioExampleIndex;
    private String studioFeedback = "";
    private boolean studioFeedbackError;
    private String studioCheckedDraft;
    private java.util.List<dev.relaylyrics.client.studio.StudioEditorHelp.Notice> studioNotices = java.util.List.of();
    private int studioErrorLine = -1;
    private boolean showWorldSubTabs() {
        return false;
    }
    private boolean isStudioTabActive() {
        return showWorldSubTabs() && worldStudioTab && preferences.isLyricaStudioEnabled();
    }

    private boolean isCommunityTabActive() {
        return (category != null ? category : renderedCategory) == Category.COMMUNITY && searchQuery.isBlank();
    }
    private static final String MOD_VERSION = net.fabricmc.loader.api.FabricLoader.getInstance()
            .getModContainer("lyrica").map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("");
    private final SettingsMotion.Tween railMotion = new SettingsMotion.Tween(0);
    private final SettingsMotion.Tween panelSlideMotion = new SettingsMotion.Tween(0);
    private final SettingsMotion.Tween drawerMotion = new SettingsMotion.Tween(0);
    private final SettingsMotion.Tween navTopTween = new SettingsMotion.Tween(-1);
    private final SettingsMotion.Tween navBottomTween = new SettingsMotion.Tween(-1);
    private final SettingsMotion.Tween navVisibleTween = new SettingsMotion.Tween(1);
    private boolean drawerInitialized, closing, choiceClosing;
    private int navIndicatorTargetTop = -1, navIndicatorTargetBottom = -1;
    private final dev.relaylyrics.client.music.CoverArtTexture profileAvatar = new dev.relaylyrics.client.music.CoverArtTexture();
    private dev.relaylyrics.client.ProfileReporter.Account profileAccount;
    private dev.relaylyrics.client.ProfileReporter.ProfileCard profileCard;
    private PanelButton discordButton, swapSideButton, profileButton, brandButton;
    private boolean menuRight() { return preferences.isSettingsMenuRight(); }
    private int railCurrentWidth, railVisibleWidth, navTop, navBottom;
    private Category category, renderedCategory;
    private double panelSlide = 0;
    private String calibrationStatus = "";
    private String expandedChoice = "", searchQuery = "", revealChoice = "";
    private Entry openChoiceEntry;
    private final SettingsMotion.Tween choiceMotion = new SettingsMotion.Tween(0);
    private int choiceBoxX, choiceBoxY, choiceBoxW, choiceBoxH, choiceScroll, choiceMaxScroll;
    private static final int CHOICE_ITEM_H = 21, CHOICE_HEADER_H = 24, CHOICE_PAD = 4;
    private double scrollPos, scrollTarget;
    private long lastScrollNanos;
    private RangeSlider draggedRange;
    private Entry colorEntry;
    private SettingsColor colorDraft;
    private SettingsColor.SungDraft sungDraft;
    private PanelButton removeStop;
    private int gradientX, gradientY, gradientWidth, stopDragOffset;
    private SearchField colorHex;
    private PanelButton colorApply;
    private ColorDrag colorDrag = ColorDrag.NONE;
    private boolean syncingHex;
    private int colorX, colorY, colorWidth, toneHeight, hueY, hexY;

    private enum ColorDrag { NONE, TONE, HUE, STOP }

    private boolean bridgePrompt, bridgePromptChecked, installingBridge;
    private String bridgePromptStatus = "";
    private boolean confirmRestore, editing, dragging, resizing, peeking, selectingSearch;
    private int dragX, dragY, editX, editY, editWidth, editHeight;
    private boolean resizeSquareVideo;
    private double resizeVideoAspect;
    private dev.relaylyrics.client.music.PopupSizeProfile resizeSizeProfile;
    private final dev.relaylyrics.client.music.PopupAlignment.State editorAlignment = new dev.relaylyrics.client.music.PopupAlignment.State();
    private dev.relaylyrics.client.music.PopupAlignment.Result editorGuides;
    private int editRawX, editRawY;
    private dev.relaylyrics.client.music.PopupResizeGesture.Start editorResizeStart;
    private int modalX, modalY, modalWidth, modalHeight, sidebarWidth, paneX, paneWidth;
    private int rowLeft, rowWidth, listTop, listBottom, totalHeight, scroll;
    private boolean compactNavigation, stacked;
    private int saveDelay;
    private String notice = "";
    private boolean importingTtml;
    private SearchField searchField, selectionField;
    private java.net.URI authorizationLink;
    private boolean connectingSpotify;
    private String spicyKeyDraft;
    private String translationKeyDraft = "";
    private PanelButton peekButton;
    private boolean probeSearch, drawingPanel;
    private int viewportWidth, viewportHeight;
    private double uiScale = 1, modalScale = 1;

    @Override protected double pointerX(double x) {
        double center = modalX + modalWidth / 2.0;
        return center + (super.pointerX(x) - center) / modalScale;
    }

    @Override protected double pointerY(double y) {
        double center = modalY + modalHeight / 2.0;
        return center + (super.pointerY(y) - center) / modalScale;
    }
    @Override protected double inputScale() { return uiScale; }
    private LyricsOverlay.PopupBounds previewBounds;
    private final java.util.Map<String, ButtonMotion> buttonMotions = new LinkedHashMap<>();
    private final SettingsMotion.Tween modalMotion = new SettingsMotion.Tween(0);
    private final SettingsMotion.Tween paneMotion = new SettingsMotion.Tween(1);
    private double modalAlpha = 1, paneAlpha = 1, paintAlpha = 1;
    private long frameNanos;
    private String pressedKey = "";
    private boolean pointerHeld;
    private static final class ButtonMotion {
        final SettingsMotion.Tween hover = new SettingsMotion.Tween(0), press = new SettingsMotion.Tween(1);
        final SettingsMotion.Tween toggle, expand;
        final SettingsMotion.Tween glass = new SettingsMotion.Tween(0);
        long pulseUntil;
        ButtonMotion(boolean on, boolean expanded) {
            toggle = new SettingsMotion.Tween(on ? 1 : 0);
            expand = new SettingsMotion.Tween(expanded ? 1 : 0);
        }
    }
    private long probeTime = Long.MIN_VALUE;
    private int probeMouseX = -1, probeMouseY = -1;
    private long now() { return probeTime == Long.MIN_VALUE ? System.nanoTime() : probeTime; }
    private boolean motionEnabled() { return preferences.isLyricsAnimations(); }
    private int ink(int color) { return SettingsMotion.opacity(color, paintAlpha); }
    private int textInk(int color) {
        int faded = ink(color);
        // Legacy text treats alpha 0..3 as unspecified/opaque. Zero-opacity text is skipped.
        return faded >>> 24 < 4 ? faded & 0xFFFFFF | 0x04000000 : faded;
    }
    // Minecraft TTF glyphs use a baseline seven pixels below the draw origin.
    // Center Inter's visible cap/x-height rather than assuming vanilla's 9px font.
    private int textY(double center, double scale) {
        return (int) Math.round(center - (compactNavigation ? 4.25 : 2.75) * scale);
    }
    private void enterPane() { paneMotion.snap(0); }
    private String motionKey(ButtonKind kind, Entry entry, String label) {
        return kind + ":" + (entry == null ? "" : entry.key) + ":" + label;
    }
    private ButtonMotion motion(String key, Entry entry) {
        return buttonMotions.computeIfAbsent(key, ignored -> new ButtonMotion(
                entry != null && entry.kind == Kind.TOGGLE && entry.value.get().equals("@options.on"),
                entry != null && entry.kind == Kind.GROUP && entry.value.get().contains("collapse")));
    }
    private void activate(String key, Entry entry, Runnable action) {
        motion(key, entry).pulseUntil = now() + SettingsMotion.PRESS * 1_000_000L;
        action.run();
    }

    private final Category initialCategory;

    public LyricsConfigScreen(Screen parent) { this(parent, RelayLyricsClient.preferences(), null); }
    public LyricsConfigScreen(Screen parent, Category initialCategory) { this(parent, RelayLyricsClient.preferences(), initialCategory); }
    LyricsConfigScreen(Screen parent, ClientPreferences preferences) { this(parent, preferences, null); }
    LyricsConfigScreen(Screen parent, ClientPreferences preferences, Category initialCategory) {
        super(Component.translatable("config.relaylyrics.settings.title")); this.parent = parent;
        this.preferences = preferences; this.initialCategory = initialCategory; this.catalog = new LyricsSettingsCatalog(preferences, this);
        if (RelayLyricsClient.music() != null && !RelayLyricsClient.music().support().availableVersion().isBlank()) notice = status("updates");
    }
    private void savePreferences() { if (preferences == RelayLyricsClient.preferences()) preferences.save(); }
    @Override protected void init() {
        if (!drawerInitialized) {
            drawerInitialized = true;
            closing = false;
            boolean probe = System.getProperties().stringPropertyNames().stream()
                    .anyMatch(key -> key.startsWith("lyrica.config") && Boolean.getBoolean(key));
            drawerMotion.snap(probe || !motionEnabled() ? 1 : 0);
            if (!probe && initialCategory != null && catalog.categories().contains(initialCategory)) {
                category = renderedCategory = initialCategory;
            } else if (!probe && preferences == RelayLyricsClient.preferences()
                    && lastCategory != null
                    && catalog.categories().contains(lastCategory)
                    && (System.nanoTime() - lastClosedNanos) <= REOPEN_MEMORY_NANOS) {
                category = renderedCategory = lastCategory;
                pendingRestoreScroll = lastScroll;
            }
        }
        if (!bridgePromptChecked) {
            bridgePromptChecked = true;
            bridgePrompt = preferences == RelayLyricsClient.preferences() && WindowsBridgeInstaller.missing();
        }
        profileAccount = dev.relaylyrics.client.PresencePlatform.profileAccount();
        profileCard = dev.relaylyrics.client.ProfileReporter.cachedProfile(profileAccount);
        applyProfileAvatar();
        if (profileAccount != null) {
            var expected = profileAccount;
            dev.relaylyrics.client.ProfileReporter.loadProfile(expected).thenAccept(loaded ->
                    Minecraft.getInstance().execute(() -> {
                        if (loaded != null && expected.equals(profileAccount)) {
                            profileCard = loaded;
                            applyProfileAvatar();
                        }
                    }));
        }
        viewportWidth = width; viewportHeight = height;
        applyUiScale();
    }
    private void applyProfileAvatar() {
        if (profileCard != null && profileCard.avatarUrl() != null && !profileCard.avatarUrl().isBlank()) {
            profileAvatar.update(profileCard.avatarUrl());
        } else if (profileAccount != null) {
            String uuid = profileAccount.uuid().toString().replace("-", "");
            profileAvatar.update("https://mc-heads.net/avatar/" + uuid + "/160");
        }
    }
    private String profilePrimaryName() {
        if (profileCard != null && !profileCard.primaryName().isBlank()) return profileCard.primaryName();
        if (profileAccount != null && profileAccount.name() != null && !profileAccount.name().isBlank()) return profileAccount.name();
        return Component.translatable("config.relaylyrics.settings.profile").getString();
    }
    private String profileHandle() {
        if (profileCard != null && !profileCard.handle().isBlank()) return profileCard.handle();
        if (profileAccount != null && profileAccount.name() != null && !profileAccount.name().isBlank()) return "@" + profileAccount.name();
        return "";
    }
    private String brandTitle() {
        return MOD_VERSION.isBlank() ? "Lyrica" : "Lyrica - " + MOD_VERSION;
    }
    private void applyUiScale() {
        uiScale = ResponsiveLyricsLayout.scale(viewportWidth, viewportHeight) * preferences.getSettingsUiScale();
        width = (int) Math.ceil(viewportWidth / uiScale); height = (int) Math.ceil(viewportHeight / uiScale);
        rebuild();
    }

    private void rebuild() {
        boolean keepSearchFocus = searchField != null && searchField.isFocused();
        int searchCursor = searchField == null ? searchQuery.length() : searchField.getCursorPosition();
        clearWidgets(); rows.clear(); rowViews.clear(); rowOwners.clear(); listMotion.clear(); navigation.clear(); searchField = null; peekButton = null; discordButton = null; swapSideButton = null; profileButton = null; brandButton = null; worldTabGeneral = null; worldTabStudio = null; studioApplyButton = null; studioExampleButton = null; studioResetButton = null; studioCurveToggleButton = null; studioPresetButton = null; studioInsertBezierButton = null; studioPlayButton = null;
        if (!preferences.isLyricaStudioEnabled()) worldStudioTab = false;
        if (!isStudioTabActive()) studioEditorFocused = false;
        communityTiles.clear();
        modalWidth = Math.min(width, Math.clamp((int) (width * .31), 270, 390));
        modalHeight = height;
        modalX = menuRight() ? width - modalWidth : 0;
        modalY = 0;
        compactNavigation = modalWidth < 330;
        sidebarWidth = 46;
        if (railCurrentWidth < sidebarWidth) railCurrentWidth = sidebarWidth;
        paneX = menuRight() ? modalX : modalX + sidebarWidth;
        paneWidth = modalWidth - sidebarWidth;
        rowLeft = paneX + 12;
        rowWidth = paneWidth - 24;
        stacked = rowWidth < 210;
        boolean subTabs = showWorldSubTabs();
        boolean studioEditor = isStudioTabActive();
        int studioReserve = studioEditor ? Math.clamp(modalHeight / 2 - 20, 148, 210) : 0;
        studioCardTop = modalY + (modalHeight < 250 ? 52 : 66) + (subTabs ? 24 : 0);
        listTop = studioCardTop + studioReserve;
        listBottom = modalY + modalHeight - (notice.isEmpty() ? 12 : 38);
        if (bridgePrompt) { buildBridgePrompt(); return; }
        if (colorEntry != null) { buildColorEditor(); return; }
        if (confirmRestore) { buildRestoreConfirmation(); return; }
        if (editing) { buildEditor(); return; }

        int navY = 10;
        int headerBtnH = 20;
        int closeX = paneX + paneWidth - 30;
        searchField = addRenderableWidget(new SearchField(rowLeft, modalHeight < 250 ? 28 : 36, Math.max(40, rowWidth), 21));
        searchField.setValue(searchQuery);
        searchField.moveCursorTo(Math.clamp(searchCursor, 0, searchQuery.length()), false);
        searchField.setResponder(value -> {
            boolean hadSubTabs = showWorldSubTabs();
            boolean hadCommunity = isCommunityTabActive();
            searchQuery = value; closeChoice(); snapScroll(0);
            if (hadSubTabs != showWorldSubTabs() || hadCommunity != isCommunityTabActive()) rebuild();
            else rebuildRows(false, true);
        });
        if (keepSearchFocus) {
            setFocused(searchField);
            searchField.setFocused(true);
        }
        if (subTabs) {
            int tabY = (modalHeight < 250 ? 28 : 36) + 25;
            boolean editorEnabled = preferences.isLyricaStudioEnabled();
            int tabCount = 2;
            int gap = 4;
            int tabW = (rowWidth - gap * (tabCount - 1)) / tabCount;
            worldTabGeneral = addPanelButton(Component.translatable("config.relaylyrics.world.tab.general"),
                    rowLeft, tabY, tabW, 18, () -> selectWorldTab(false), ButtonKind.OPTION, null);
            worldTabGeneral.selected = !worldStudioTab;
            if (editorEnabled) {
                worldTabStudio = addPanelButton(Component.translatable("config.relaylyrics.world.tab.studio"),
                        rowLeft + tabW + gap, tabY, tabW, 18, () -> selectWorldTab(true), ButtonKind.OPTION, null);
                worldTabStudio.selected = worldStudioTab;
            }

        }
        if (isCommunityTabActive()) buildCommunity();
        if (isStudioTabActive()) {
            if (!studioBufferLoaded) {
                studioBuffer.setText(preferences.getLyricaStudioScript());
                studioBufferLoaded = true;
                String compileErr = dev.relaylyrics.client.studio.LyricaStudioRuntime.lastCompileError();
                if (!compileErr.isEmpty()) {
                    studioFeedback = compileErr;
                    studioFeedbackError = true;
                    studioErrorLine = dev.relaylyrics.client.studio.LyricaStudioRuntime.lastErrorLine();
                }
            }
            int reserve = Math.max(120, listTop - studioCardTop);
            studioBoxX = rowLeft + 6;
            studioBoxY = studioCardTop + 16;
            studioBoxW = Math.max(80, rowWidth - 12);
            studioBoxH = Math.max(54, reserve - 58);
            int btnY = studioBoxY + studioBoxH + 5;
            int btnGap = 4;
            int btnW = Math.max(36, (studioBoxW - btnGap * 3) / 4);
            studioApplyButton = addPanelButton(Component.translatable("config.relaylyrics.lyrica_studio.editor.apply"),
                    studioBoxX, btnY, btnW, 18, this::applyStudioScript, ButtonKind.ACTION, null);
            studioExampleButton = addPanelButton(Component.translatable("config.relaylyrics.lyrica_studio.editor.example"),
                    studioBoxX + btnW + btnGap, btnY, btnW, 18, this::loadNextStudioExample, ButtonKind.ACTION, null);
            studioResetButton = addPanelButton(Component.translatable("config.relaylyrics.lyrica_studio.editor.reset"),
                    studioBoxX + (btnW + btnGap) * 2, btnY, btnW, 18, this::resetStudioScript, ButtonKind.ACTION, null);
            studioCurveToggleButton = addPanelButton(
                    Component.translatable(studioCurveMode ? "config.relaylyrics.lyrica_studio.editor.script" : "config.relaylyrics.lyrica_studio.editor.curves"),
                    studioBoxX + (btnW + btnGap) * 3, btnY, studioBoxW - (btnW + btnGap) * 3, 18,
                    () -> { studioCurveMode = !studioCurveMode; studioEditorFocused = false; rebuild(); }, ButtonKind.OPTION, null);
            studioCurveToggleButton.selected = studioCurveMode;
            if (studioCurveMode) {
                int halfW = Math.max(40, (studioBoxW - 14) / 2);
                int subBtnY = studioBoxY + studioBoxH - 18;
                int halfBtnW = Math.max(28, (halfW - 4) / 2);
                studioPresetButton = addPanelButton(Component.translatable("config.relaylyrics.lyrica_studio.curves.preset"),
                        studioBoxX + 2, subBtnY, halfBtnW, 16, this::cycleCurvePreset, ButtonKind.OPTION, null);
                studioInsertBezierButton = addPanelButton(Component.translatable("config.relaylyrics.lyrica_studio.curves.insert"),
                        studioBoxX + 2 + halfBtnW + 4, subBtnY, halfW - halfBtnW - 4, 16, this::insertBezierIntoScript, ButtonKind.ACTION, null);
                int rightX = studioBoxX + halfW + 10;
                int rightW = studioBoxW - halfW - 12;
                studioPlayButton = addPanelButton(Component.literal(previewPlaying ? "Pause" : "Play"),
                        rightX, subBtnY, Math.min(48, rightW), 16, this::togglePreviewPlayback, ButtonKind.OPTION, null);
            }
        }
        boolean tightRail = modalHeight < 280;
        int brandH = tightRail ? 22 : 26;
        int profileH = tightRail ? 26 : 32;
        int utilH = tightRail ? 20 : 24;
        int footerGap = tightRail ? 3 : 4;
        int footerPad = tightRail ? 6 : 8;
        int brandY = modalHeight - footerPad - brandH;
        int profileY = brandY - footerGap - profileH;
        int swapY = profileY - 12 - utilH;
        int discordY = swapY - footerGap - utilH;
        int footerReserve = modalHeight - discordY + 10;
        List<Category> categories = catalog.categories();
        navTop = navY;
        int navSpace = Math.max(0, modalHeight - navY - footerReserve);
        int navGap = navSpace < categories.size() * 28 ? 3 : 6;
        int navCircle = Math.clamp((navSpace - Math.max(0, categories.size() - 1) * navGap)
                / Math.max(1, categories.size()), 14, 30);
        int railBaseX = menuRight() ? width - sidebarWidth : 0;
        int navX = railBaseX + (sidebarWidth - navCircle) / 2;
        for (Category candidate : categories) {
            PanelButton tab = addPanelButton(Component.translatable(candidate.key), navX, navY, navCircle, navCircle,
                    () -> changeCategory(candidate), ButtonKind.NAV, null);
            tab.navigationCategory = candidate;
            tab.selected = candidate == category && searchQuery.isBlank();
            navigation.add(tab);
            navY += navCircle + navGap;
        }
        navBottom = navY - navGap;
        navIndicatorTargetTop = -1;
        navIndicatorTargetBottom = -1;
        navTopTween.snap(-1);
        navBottomTween.snap(-1);
        discordButton = addPanelButton(Component.translatable("config.relaylyrics.settings.discord"), railBaseX + 6, discordY, sidebarWidth - 12, utilH,
                this::openDiscord, ButtonKind.DISCORD, null);
        swapSideButton = addPanelButton(Component.translatable("config.relaylyrics.settings.swap_side"), railBaseX + 6, swapY, sidebarWidth - 12, utilH,
                this::toggleMenuSide, ButtonKind.SWAP, null);
        profileButton = addPanelButton(Component.literal(profilePrimaryName()), railBaseX + 6, profileY, sidebarWidth - 12, profileH,
                this::openProfileOnSite, ButtonKind.PROFILE, null);
        brandButton = addPanelButton(Component.literal(brandTitle()), railBaseX + 6, brandY, sidebarWidth - 12, brandH,
                this::openWebsite, ButtonKind.BRAND, null);
        int headerY = modalHeight < 250 ? 6 : 11;
        addPanelButton(Component.translatable("config.relaylyrics.settings.close"), closeX, headerY, headerBtnH, headerBtnH,
                this::onClose, ButtonKind.CLOSE, null).setTooltip(Tooltip.create(Component.translatable("config.relaylyrics.settings.close")));
        peekButton = null;

        rebuildRows(false, true);
        if (pendingRestoreScroll >= 0) {
            snapScroll(pendingRestoreScroll);
            positionRows();
            pendingRestoreScroll = -1;
        }
    }

    private void rebuildRows(boolean animate, boolean replace) {
        if (replace) {
            for (Row old : rowViews.values()) discardRow(old);
            rowViews.clear(); rows.clear(); listMotion.clear();
        }
        for (PanelButton tab : navigation) tab.selected = tab.navigationCategory == category && searchQuery.isBlank();
        List<Row> desired = new ArrayList<>();
        List<Entry> entries;
        var sections = new LinkedHashMap<String, Category>();
        Category activeCategory = category != null ? category : renderedCategory;
        if (isCommunityTabActive() || searchQuery.isBlank() && activeCategory == null) entries = List.of();
        else if (searchQuery.isBlank() && activeCategory == Category.WORLD && worldStudioTab && preferences.isLyricaStudioEnabled()) entries = catalog.worldStudioEntries();
        else if (searchQuery.isBlank()) entries = catalog.entries(activeCategory);
        else {
            var matches = new LinkedHashMap<String, Entry>();
            String[] query = normalize(searchQuery).split("\\s+");
            for (Category source : catalog.categories()) for (Entry entry : catalog.searchEntries(source)) {
                if (entry.kind == Kind.GROUP) continue;
                String haystack = normalize(I18n.get(entry.key) + " " + description(entry) + " " + I18n.get(source.key));
                boolean found = true;
                for (String word : query) if (!haystack.contains(word)) { found = false; break; }
                if (found && !matches.containsKey(entry.key)) { matches.put(entry.key, entry); sections.put(entry.key, source); }
            }
            entries = List.copyOf(matches.values());
        }
        var sectionCounts = entries.stream().collect(java.util.stream.Collectors.groupingBy(entry -> entry.section,java.util.stream.Collectors.counting()));
        int offset = 0;
        String previousSection = "";
        for (Entry entry : entries) {
            boolean toggle = entry.kind == Kind.TOGGLE;
            int labelWidth = entry.kind == Kind.INFO ? rowWidth - 20 : entry.kind == Kind.GROUP ? rowWidth - 46
                    : toggle ? rowWidth - 58 : stacked ? rowWidth - 20 : rowWidth - controlWidth() - 26;
            labelWidth = Math.max(60, labelWidth);
            int labelLines = font.split(ui(Component.translatable(entry.key)), (int) (labelWidth / .86)).size();
            String detail = searchQuery.isBlank() ? "" : I18n.get(sections.get(entry.key).key);
            int detailLines = detail.isBlank() ? 0 : Math.min(2, font.split(ui(Component.literal(detail)), (int) (labelWidth / .74)).size());
            int labelStep = 11, detailStep = 9;
            int textHeight = Math.max(labelStep, labelLines * labelStep) + (detailLines == 0 ? 0 : 2 + detailLines * detailStep);
            if (entry.kind == Kind.INFO) textHeight += Math.min(2, Math.max(1, font.split(ui(text(entry.value.get())), (int) ((rowWidth - 20) / .74)).size())) * 10 + 4;
            boolean below = entry.kind == Kind.TEXT || stacked && !toggle && entry.kind != Kind.GROUP && entry.kind != Kind.INFO;
            int rowHeight = entry.kind == Kind.GROUP ? 28
                    : entry.kind == Kind.INFO ? Math.max(36, textHeight + 12)
                    : below ? textHeight + 12 + 26
                    : detailLines == 0 ? Math.max(30, labelLines * 11 + 14)
                    : Math.max(32, textHeight + 12);
            Row row = new Row(entry, offset, rowHeight, 0,
                    labelWidth, detail, below);
            row.id = entry.section + "|" + entry.key;
            row.sectionStart = !entry.section.equals(previousSection);
            row.caption = row.sectionStart && entry.kind != Kind.GROUP && sectionCounts.getOrDefault(entry.section,0L) > 1 && hasTranslation("config.relaylyrics.section." + entry.section)
                    ? "config.relaylyrics.section." + entry.section : "";
            row.inset = row.sectionStart ? row.caption.isEmpty() ? (desired.isEmpty() ? 0 : 10) : (desired.isEmpty() ? 20 : 28) : 0;
            Row old = rowViews.get(row.id);
            if (old != null && old.baseHeight == row.baseHeight && old.height == row.height
                    && old.entry.kind == entry.kind && old.entry.options.equals(entry.options) && old.below == row.below
                    && old.labelWidth == row.labelWidth && old.detail.equals(row.detail)) {
                old.entry.refreshFrom(entry);
                old.offset = offset; old.sectionStart = row.sectionStart; old.caption = row.caption; old.inset = row.inset;
                row = old;
            } else {
                if (old != null) discardRow(old);
                createControl(row);
                for (var control : row.widgets) rowOwners.put(control,row);
                rowViews.put(row.id,row);
            }
            desired.add(row); previousSection = entry.section; offset += row.height + row.inset;
        }
        listMotion.retarget(desired.stream().map(row -> new SettingsListMotion.Item(row.id,row.height + row.inset)).toList(), now(), animate && motionEnabled(), replace);
        updateRowMotion();
        refreshValues();
    }

    private static boolean hasTranslation(String key) { return !I18n.get(key).equals(key); }
    private static String normalize(String text) {
        return Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }
    private static String description(Entry entry) {
        if (hasTranslation(entry.key + ".desc")) return net.minecraft.locale.Language.getInstance().getOrDefault(entry.key + ".desc");
        return hasTranslation(entry.key + ".hint") ? net.minecraft.locale.Language.getInstance().getOrDefault(entry.key + ".hint") : "";
    }
    private int controlWidth() { return stacked ? Math.max(80, rowWidth - 20) : Math.clamp(rowWidth * 42 / 100, 96, 146); }
    private PanelButton addPanelButton(Component message, int x, int y, int width, int height, Runnable action, ButtonKind kind, Entry entry) {
        return addRenderableWidget(new PanelButton(x, y, width, height, message, action, kind, entry));
    }
    private PanelButton button(Component message, int x, int y, int width, Runnable action) {
        return addPanelButton(message, x, y, width, 24, action, ButtonKind.ACTION, null);
    }
    private void createControl(Row row) {
        Entry entry = row.entry;
        if (entry.kind == Kind.TEXT) {
            SearchField field = new SearchField(rowLeft + 10, 0, rowWidth - 20, 22, entry);
            field.setMaxLength(entry.masked ? 256 : entry.key.endsWith("gemini.direction") || entry.key.endsWith("world_gemini.direction") ? 500 : 100);
            field.setValue(entry.value.get());
            field.setResponder(value -> { entry.setText.accept(value); if (!entry.masked) saveDelay = 10; });
            row.add(addRenderableWidget(field), 0);
            return;
        }
        if (entry.kind == Kind.INFO) {
            PanelButton info = addPanelButton(text(entry.value.get()), rowLeft + 10, 0, rowWidth - 20,
                    Math.max(20, row.baseHeight - 10), () -> { }, ButtonKind.INFO, entry);
            info.active = false;
            info.setTooltip(Tooltip.create(text(entry.value.get())));
            row.add(info, 4);
            return;
        }
        int controlWidth = entry.kind == Kind.TOGGLE ? 32 : entry.kind == Kind.GROUP ? 20 : controlWidth();
        int x = rowLeft + rowWidth - controlWidth - 10;
        if (row.below) x = rowLeft + 10;
        if (entry.kind == Kind.RANGE) {
            row.add(addRenderableWidget(new RangeSlider(x, controlWidth, entry)), 0);
        } else if (entry.kind == Kind.SLIDER) {
            row.add(addPanelButton(Component.literal("−"), x, 0, 18, 20, () -> setNumber(entry, entry.number.getAsDouble() - entry.step, true), ButtonKind.ACTION, entry), 0);
            row.add(addRenderableWidget(new SettingSlider(x + 21, 0, controlWidth - 42, entry)), 0);
            row.add(addPanelButton(Component.literal("+"), x + controlWidth - 18, 0, 18, 20, () -> setNumber(entry, entry.number.getAsDouble() + entry.step, true), ButtonKind.ACTION, entry), 0);
        } else {
            ButtonKind kind = entry.kind == Kind.TOGGLE ? ButtonKind.TOGGLE : entry.kind == Kind.GROUP ? ButtonKind.GROUP : ButtonKind.ACTION;
            PanelButton control = addPanelButton(valueText(entry), x, 0, controlWidth, entry.kind == Kind.TOGGLE ? 18 : 20, () -> {
                if (entry.kind == Kind.CHOICE) openChoice(entry);
                else if (entry.kind == Kind.COLOR || entry.kind == Kind.SUNG_COLOR) {
                    colorEntry = entry;
                    if (entry.kind == Kind.SUNG_COLOR) sungDraft = new SettingsColor.SungDraft(preferences.getSungTextColor());
                    colorDraft = new SettingsColor(sungDraft == null ? entry.selected.getAsInt() : sungDraft.rgb());
                    rebuild();
                }
                else { entry.activate.run(); changed(entry, true); }
            }, kind, entry);
            row.add(control, 0);
        }
        // Choice options open in a floating capsule picker overlay (lyrica.fakiz.dev style).
    }
    private Component valueText(Entry entry) {
        return text(entry.value.get());
    }
    private static Component text(String value) {
        if (value == null || value.isBlank()) return Component.literal("—");
        return value.startsWith("@") ? Component.translatable(value.substring(1)) : Component.literal(value);
    }
    private Component ui(Component value) { return PlatformTextStyles.withFont(value, compactNavigation ? UI_COMPACT : UI_FONT); }
    private Component bold(Component value) { return PlatformTextStyles.withFont(value, compactNavigation ? UI_COMPACT_BOLD : UI_BOLD); }
    private void discardRow(Row row) {
        if (row.widgets.contains(draggedRange)) draggedRange = null;
        for (var control : row.widgets) { if (getFocused() == control) setFocused(null); removeWidget(control); rowOwners.remove(control); }
    }
    private void updateRowMotion() {
        var frames = listMotion.sample(now(),motionEnabled());
        var retained = new java.util.HashSet<String>(); rows.clear();
        double height = 0;
        for (var frame : frames) {
            Row row = rowViews.get(frame.id()); if (row == null) continue;
            retained.add(frame.id()); row.visualOffset = frame.y(); row.visualHeight = frame.height(); row.opacity = frame.opacity();
            if (frame.leaving() != row.leaving) {
                if (frame.leaving()) {
                    for (var control : row.widgets) { row.enabled.put(control,control.active); control.active = false; if (getFocused() == control) setFocused(null); }
                } else for (var control : row.widgets) control.active = row.enabled.getOrDefault(control,true);
                row.leaving = frame.leaving();
            }
            rows.add(row); height = frame.y() + frame.height();
        }
        var iterator = rowViews.entrySet().iterator();
        while (iterator.hasNext()) { var entry = iterator.next(); if (!retained.contains(entry.getKey())) { discardRow(entry.getValue()); iterator.remove(); } }
        totalHeight = (int) Math.ceil(height);
        int limit = maxScroll();
        scroll = Math.clamp(scroll, 0, limit);
        scrollTarget = Math.clamp(scrollTarget, 0, limit);
        scrollPos = Math.clamp(scrollPos, 0, limit);
        positionRows();
    }
    private void snapScroll(int next) {
        scroll = Math.clamp(next, 0, maxScroll());
        scrollPos = scrollTarget = scroll;
    }
    private int rowTop(Row row) { return listTop + (int) Math.round(row.visualOffset) - scroll; }
    private int contentTop(Row row) { return rowTop(row) + row.inset - (int) Math.round((1-row.opacity)*8); }
    private int rowBottom(Row row) { return rowTop(row) + (int) Math.ceil(row.visualHeight); }
    private double rowOpacity(AbstractWidget widget) { Row row = rowOwners.get(widget); return row == null ? 1 : row.opacity; }
    private boolean clipRowWidget(GuiGraphicsExtractor context, AbstractWidget widget) {
        Row row = rowOwners.get(widget); if (row == null) return false;
        int top = Math.clamp(rowTop(row) + row.inset,listTop,listBottom);
        int bottom = Math.clamp(rowBottom(row),top,listBottom);
        GuiTransform.enableScissor(context,rowLeft,top,rowLeft+rowWidth,bottom); return true;
    }
    private void positionRows() {
        for (Row row : rows) {
            int top = contentTop(row);
            for (int index = 0; index < row.widgets.size(); index++) {
                AbstractWidget widget = row.widgets.get(index);
                int localY = row.widgetOffsets.get(index);
                int y = top + (localY == 0 ? row.below ? row.baseHeight - widget.getHeight() - 6 : (row.baseHeight - widget.getHeight()) / 2 : localY);
                widget.setY(y);
                widget.visible = row.opacity > .001 && y >= listTop && y + widget.getHeight() <= listBottom && y < rowBottom(row) && y + widget.getHeight() > rowTop(row) + row.inset;
            }
        }
    }
    private int maxScroll() { return Math.max(0, totalHeight - (listBottom - listTop)); }
    // Scrollbar drag (ported from the 1.8.9 port): the bar used to be a wheel-only indicator.
    private boolean scrollbarDragging;
    private double scrollbarGrab;
    private int scrollbarThumb() { int track = listBottom - listTop; return Math.max(18, track * track / Math.max(1, totalHeight)); }
    private int scrollbarThumbY() {
        int track = listBottom - listTop, max = maxScroll();
        return listTop + (max == 0 ? 0 : (track - scrollbarThumb()) * scroll / max);
    }
    private boolean overScrollbar(double x, double y) {
        int barX = rowLeft + rowWidth + 7;
        return maxScroll() > 0 && x >= barX - 4 && x <= barX + 8 && y >= listTop && y <= listBottom;
    }
    private void dragScrollbarTo(double y) {
        int range = Math.max(1, (listBottom - listTop) - scrollbarThumb());
        snapScroll((int) Math.round(Math.clamp((y - scrollbarGrab - listTop) / range, 0, 1) * maxScroll()));
        positionRows();
    }
    private void changeCategory(Category next) {
        if (next != Category.JI_AFK) MusicRhythm.cancelCalibration();
        boolean hadSubTabs = showWorldSubTabs();
        boolean hadCommunity = isCommunityTabActive();
        if (next != Category.WORLD) worldStudioTab = false;
        if (next == category && searchQuery.isBlank()) {
            category = null;
            closeChoice();
            for (PanelButton tab : navigation) tab.selected = false;
            return;
        }
        category = next;
        renderedCategory = next;
        searchQuery = ""; snapScroll(0); closeChoice();
        if (!notice.isEmpty()) { notice = ""; listBottom = modalY + modalHeight - 12; }
        if (searchField != null) searchField.setValue("");
        if (hadSubTabs != showWorldSubTabs() || hadCommunity != isCommunityTabActive()) {
            enterPane();
            rebuild();
        }
        else rebuildRows(true, true);
    }
    private void closeChoice() {
        expandedChoice = "";
        if (openChoiceEntry != null && motionEnabled() && probeTime == Long.MIN_VALUE) {
            choiceClosing = true;
            return;
        }
        openChoiceEntry = null;
        choiceClosing = false;
        choiceScroll = 0;
        choiceMaxScroll = 0;
        choiceMotion.snap(0);
    }
    private void openChoice(Entry entry) {
        if (entry.key.equals(expandedChoice) && openChoiceEntry != null && !choiceClosing) {
            closeChoice();
            return;
        }
        expandedChoice = entry.key;
        openChoiceEntry = entry;
        choiceClosing = false;
        choiceScroll = 0;
        choiceMotion.snap(0);
    }
    private void buildColorEditor() {
        modalWidth = Math.min(350, modalWidth);
        boolean sung = sungDraft != null;
        boolean defaultMode = sung && sungDraft.value().mode() == Mode.DEFAULT;
        boolean gradient = sung && sungDraft.gradient();
        modalHeight = sung ? defaultMode ? 88 : Math.clamp(height - 12, gradient ? 154 : 130, gradient ? 314 : 254)
                : Math.min(252, modalHeight);
        modalX = (width - modalWidth) / 2;
        modalY = (height - modalHeight) / 2;
        colorX = modalX + 14;
        colorWidth = modalWidth - 28;
        colorHex = null;
        removeStop = null;

        int footer = modalY + modalHeight - (sung ? 27 : 31);
        int buttonWidth = (colorWidth - 8) / 2;
        if (sung) {
            int tabWidth = (colorWidth - 8) / Mode.values().length;
            for (Mode mode : Mode.values()) {
                var tab = addPanelButton(sungModeLabel(mode), colorX + mode.ordinal() * (tabWidth + 4),
                        modalY + 22, tabWidth, 18, () -> {
                            sungDraft.mode(mode);
                            colorDraft.setRgb(sungDraft.rgb());
                            rebuild();
                        }, ButtonKind.OPTION, null);
                tab.selected = sungDraft.value().mode() == mode;
            }
        }
        int footerHeight = sung ? 21 : 28;
        addPanelButton(Component.translatable("gui.cancel"), colorX, footer, buttonWidth, footerHeight,
                () -> closeColorEditor(false), ButtonKind.ACTION, null);
        colorApply = addPanelButton(Component.translatable("gui.done"), colorX + buttonWidth + 8, footer, buttonWidth, footerHeight,
                () -> closeColorEditor(true), ButtonKind.ACTION, null);
        if (defaultMode) return;

        gradientX = colorX + 6;
        gradientY = modalY + 64;
        gradientWidth = colorWidth - 12;
        colorY = modalY + (gradient ? 86 : sung ? 46 : 26);
        if (sung) {
            hexY = footer - 22;
            hueY = hexY - 14;
            toneHeight = Math.max(2, hueY - colorY - 4);
        } else {
            toneHeight = modalHeight - 100;
            hueY = colorY + toneHeight + 5;
            hexY = hueY + 16;
        }

        colorHex = addRenderableWidget(new SearchField(colorX + 24, hexY, 84, sung ? 18 : 20, colorEntry));
        colorHex.setMaxLength(16);
        colorHex.setValue(SettingsColor.hex(colorDraft.rgb()));
        colorHex.setResponder(value -> {
            if (syncingHex) return;
            String digits = value.startsWith("#") ? value.substring(1) : value;
            colorApply.active = digits.matches("[0-9a-fA-F]{6}");
            if (colorApply.active) {
                colorDraft.setRgb(Integer.parseInt(digits, 16));
                if (sungDraft != null) sungDraft.color(colorDraft.rgb());
            }
        });
        if (gradient) {
            int scopeWidth = (colorWidth - 4) / 2;
            for (Scope scope : Scope.values()) {
                var label = Component.translatable("config.relaylyrics.sung_text_color.scope."
                        + scope.name().toLowerCase(java.util.Locale.ROOT));
                var choice = addPanelButton(label, colorX + scope.ordinal() * (scopeWidth + 4),
                        modalY + 42, scopeWidth, 18, () -> {
                            sungDraft.scope(scope);
                            rebuild();
                        }, ButtonKind.OPTION, null);
                choice.selected = sungDraft.value().scope() == scope;
            }
            int removeWidth = colorWidth - 114;
            removeStop = addPanelButton(Component.translatable("config.relaylyrics.sung_text_color.remove"),
                    colorX + 114, hexY, removeWidth, 18, this::removeGradientStop, ButtonKind.ACTION, null);
            removeStop.active = sungDraft.canRemove();
            removeStop.setTooltip(Tooltip.create(Component.translatable("config.relaylyrics.sung_text_color.remove")));
        }
        int swatchSize = colorWidth < 176 ? 9 : 12;
        for (int i = 0; i < colorEntry.colorPresets.size(); i++) {
            int rgb = colorEntry.colorPresets.get(i);
            PanelButton preset = addPanelButton(Component.literal(SettingsColor.hex(rgb)),
                    colorX + colorWidth - swatchSize - (colorEntry.colorPresets.size() - 1 - i) * (swatchSize + 2),
                    hexY + (20 - swatchSize) / 2, swatchSize, swatchSize, () -> { colorDraft.setRgb(rgb); syncColorHex(); }, ButtonKind.SWATCH, null);
            preset.swatch = 0xFF000000 | rgb;
            preset.setTooltip(Tooltip.create(Component.literal(SettingsColor.hex(rgb))));
        }
    }

    private void closeColorEditor(boolean apply) {
        if (apply && !colorApply.active) return;
        if (apply) {
            if (sungDraft == null) colorEntry.select.accept(colorDraft.rgb());
            else preferences.setSungTextColor(sungDraft.value());
            savePreferences();
        }
        colorEntry = null;
        colorDraft = null;
        sungDraft = null;
        removeStop = null;
        selectionField = null;
        selectingSearch = false;
        colorHex = null;
        colorApply = null;
        colorDrag = ColorDrag.NONE;
        rebuild();
    }

    private void syncColorHex() {
        syncingHex = true;
        try { colorHex.setValue(SettingsColor.hex(colorDraft.rgb())); }
        finally { syncingHex = false; }
        colorApply.active = true;
    }

    private static Component sungModeLabel(Mode mode) {
        return Component.translatable("config.relaylyrics.sung_text_color." + mode.name().toLowerCase(java.util.Locale.ROOT));
    }

    private int gradientPosition(double x) {
        return (int) Math.round(Math.clamp((x - gradientX) / (gradientWidth - 1), 0, 1) * SungTextColor.RANGE);
    }

    private void selectGradientColor() {
        colorDraft.setRgb(sungDraft.rgb());
        syncColorHex();
        removeStop.active = sungDraft.canRemove();
    }

    private void removeGradientStop() {
        if (!sungDraft.canRemove()) return;
        sungDraft.remove();
        selectGradientColor();
    }

    private void updateColorDrag(double x, double y) {
        if (colorDrag == ColorDrag.STOP) {
            sungDraft.move(gradientPosition(x) + stopDragOffset);
            return;
        }
        float horizontal = (float) Math.clamp((x - colorX) / (colorWidth - 1), 0, 1);
        if (colorDrag == ColorDrag.HUE) colorDraft.setHue(horizontal);
        else colorDraft.setTone(horizontal, (float) (1 - Math.clamp((y - colorY) / (toneHeight - 1), 0, 1)));
        if (sungDraft != null) sungDraft.color(colorDraft.rgb());
        syncColorHex();
    }

    private void drawColorEditor(GuiGraphicsExtractor context) {
        RoundedGui.smoothFill(context, modalX, modalY, modalWidth, modalHeight, 12, ink(DEEP));
        RoundedGui.smoothOutline(context, modalX, modalY, modalWidth, modalHeight, 12, ink(0x38F4F4F5));
        drawUi(context, Component.translatable(colorEntry.key), colorX, modalY + 10, INK, 1, true);
        if (colorHex == null) return;
        if (sungDraft != null && sungDraft.gradient()) {
            drawSungPreview(context, sungDraft.value(), gradientX, gradientY, gradientWidth, 10);
            var stops = sungDraft.value().stops();
            for (int index = 0; index < stops.size(); index++) {
                var stop = stops.get(index);
                int x = gradientX + Math.round(stop.position() * (gradientWidth - 1f) / SungTextColor.RANGE);
                boolean selected = index == sungDraft.selected();
                context.fill(x, gradientY + 8, x + 1, gradientY + 13, ink(selected ? 0xFFFFFFFF : 0x80FFFFFF));
                drawSwatch(context, x - 4, gradientY + 11, 9, 0xFF000000 | stop.rgb(), selected);
            }
        }
        for (int dx = 0; dx < colorWidth; dx += 2) {
            float fraction = dx / (float) (colorWidth - 1);
            int left = colorX + dx, right = Math.min(left + 2, colorX + colorWidth);
            int tone = SettingsColor.argb(colorDraft.hue(), fraction, 1);
            context.fillGradient(left, colorY, right, colorY + toneHeight, ink(tone), ink(0xFF000000));
            context.fill(left, hueY, right, hueY + 10, ink(SettingsColor.argb(fraction, 1, 1)));
        }
        drawBorder(context, colorX - 1, colorY - 1, colorWidth + 2, toneHeight + 2, 0x38FFFFFF);
        int toneX = colorX + Math.round(colorDraft.saturation() * (colorWidth - 1));
        int toneY = colorY + Math.round((1 - colorDraft.brightness()) * (toneHeight - 1));
        drawSwatch(context, toneX - 5, toneY - 5, 10, 0xFF000000 | colorDraft.rgb(), true);
        int hueX = colorX + Math.round(colorDraft.hue() * (colorWidth - 1));
        RoundedGui.smoothOutline(context, hueX - 3, hueY - 2, 7, 14, 3, ink(0xFF14101B));
        RoundedGui.smoothOutline(context, hueX - 2, hueY - 1, 5, 12, 2, ink(0xFFFFFFFF));
        drawSwatch(context, colorX, hexY + 1, 18, 0xFF000000 | colorDraft.rgb(), false);
    }

    private void drawSungPreview(GuiGraphicsExtractor context, SungTextColor color, int x, int y, int w, int h) {
        int radius = h / 2;
        if (color.mode() == Mode.SOLID) {
            RoundedGui.smoothFill(context, x, y, w, h, radius, ink(0xFF000000 | color.solid()));
            return;
        }
        RoundedGui.smoothHorizontalGradient(context, x, y, w, h, radius, color, paintAlpha);
    }

    private void drawSwatch(GuiGraphicsExtractor context, int x, int y, int size, int color, boolean selected) {
        int radius = size / 2;
        RoundedGui.smoothFill(context, x, y, size, size, radius, ink(color));
        RoundedGui.smoothOutline(context, x, y, size, size, radius, ink(selected ? 0xFFFFFFFF : 0x50FFFFFF));
        if (selected) RoundedGui.smoothOutline(context, x - 1, y - 1, size + 2, size + 2, radius + 1, ink(0xFF17121D));
    }

    private void buildBridgePrompt() {
        modalWidth = Math.min(420, modalWidth);
        modalHeight = Math.min(185, modalHeight);
        modalX = (width - modalWidth) / 2;
        modalY = (height - modalHeight) / 2;
        int half = (modalWidth - 38) / 2;
        int y = modalY + modalHeight - 38;
        button(Component.translatable("config.relaylyrics.bridge.later"), modalX + 15, y, half, this::dismissBridgePrompt);
        String action = WindowsBridgeInstaller.manualOnly() ? "manual" : "download";
        var download = button(Component.translatable("config.relaylyrics.bridge." + action),
                modalX + 23 + half, y, half, this::installWindowsBridge);
        download.active = !installingBridge && !bridgePromptStatus.equals("ready");
    }

    private void dismissBridgePrompt() {
        bridgePrompt = false;
        rebuild();
    }

    private void installWindowsBridge() {
        if (WindowsBridgeInstaller.manualOnly()) { browse(WindowsBridgeInstaller.releasePage()); return; }
        installingBridge = true;
        bridgePromptStatus = "downloading";
        rebuild();
        var client = Minecraft.getInstance();
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            try { WindowsBridgeInstaller.install(); }
            catch (Exception error) { throw new java.util.concurrent.CompletionException(error); }
        }).whenComplete((ignored, error) -> client.execute(() -> {
            installingBridge = false;
            bridgePromptStatus = error == null ? "ready" : "failed";
            if (client.gui.screen() == this && bridgePrompt) rebuild();
        }));
    }

    private void drawBridgePrompt(GuiGraphicsExtractor context) {
        RoundedGui.smoothFill(context, modalX, modalY, modalWidth, modalHeight, 16, ink(DEEP));
        RoundedGui.smoothOutline(context, modalX, modalY, modalWidth, modalHeight, 16, ink(0x38F4F4F5));
        drawUi(context, Component.translatable("config.relaylyrics.bridge.title"), modalX + 15, modalY + 15, INK, 1, true);
        String detail = bridgePromptStatus.isEmpty() ? WindowsBridgeInstaller.manualOnly() ? "setup" : "prompt" : bridgePromptStatus;
        int y = modalY + 36;
        for (var line : font.split(ui(Component.translatable("config.relaylyrics.bridge." + detail)), modalWidth - 30)) {
            drawOrdered(context, line, modalX + 15, y, MUTED, .85);
            y += 11;
        }
    }

    private void buildRestoreConfirmation() {
        rowLeft = paneX + 28; rowWidth = Math.max(100, paneWidth - 56);
        button(Component.translatable("gui.cancel"), rowLeft, modalY + modalHeight - 52, Math.max(60, (rowWidth - 8) / 2),
                () -> { confirmRestore = false; rebuild(); });
        button(Component.translatable("config.relaylyrics.restore"), rowLeft + (rowWidth + 8) / 2, modalY + modalHeight - 52,
                Math.max(60, (rowWidth - 8) / 2), () -> { catalog.restore("all"); savePreferences(); confirmRestore = false; rebuild(); });
        addPanelButton(Component.translatable("config.relaylyrics.settings.close"), modalX + modalWidth - 48, modalY + 18, 30, 30,
                () -> { confirmRestore = false; rebuild(); }, ButtonKind.CLOSE, null);
    }
    @Override public dev.relaylyrics.client.music.PopupSizeProfile popupSizeProfile() {
        if ((dragging || resizing) && resizeSizeProfile != null) return resizeSizeProfile;
        var overlay = RelayLyricsClient.overlay();
        return overlay == null ? dev.relaylyrics.client.music.PopupSizeProfile.COVER_WITH_LYRICS : overlay.popupSizeProfile();
    }
    @Override public boolean videoPopupProfile() {
        var overlay = RelayLyricsClient.overlay();
        return (resizing ? resizeVideoAspect : overlay == null ? 0 : overlay.popupVideoAspect()) > 0;
    }
    @Override public boolean squareVideoPopupProfile() {
        var overlay = RelayLyricsClient.overlay();
        return resizing ? resizeSquareVideo : overlay != null && overlay.isSquareVideo();
    }
    private void buildEditor() {
        int left = Math.max(12, (width - Math.min(500, width - 24)) / 2);
        button(Component.translatable("gui.done"), width - left - 100, height - 36, 100,
                () -> { editing = false; rebuild(); });
        editWidth = Math.min(preferences.getPopupWidth(popupSizeProfile()), width - 24);
        int top = height < 240 ? 30 : 52;
        editHeight = Math.min(preferences.getPopupHeight(popupSizeProfile()), Math.max(100, height - top - 54));
        editX = Math.clamp(preferences.getLyricsX(), 12, Math.max(12, width - editSurfaceWidth() - 12));
        editY = Math.clamp(preferences.getLyricsY(), top, Math.max(top, height - editHeight - 44));
        button(Component.translatable("config.relaylyrics.reset_layout"), left, height - 36, Math.min(180, width - left * 2 - 112),
                () -> { preferences.resetLayout(); rebuild(); });
    }
    private void setNumber(Entry entry, double number, boolean immediate) {
        double snapped = entry.min + Math.round((Math.clamp(number, entry.min, entry.max) - entry.min) / entry.step) * entry.step;
        entry.setNumber.accept(Math.clamp(snapped, entry.min, entry.max)); changed(entry, immediate);
        for (Row row : rows) if (row.entry == entry)
            for (var widget : row.widgets) if (widget instanceof SettingSlider slider) slider.refresh();
    }
    private void changed(Entry entry, boolean immediate) {
        if (immediate) { savePreferences(); saveDelay = 0; } else saveDelay = 10;
        if (entry.key.equals(LyricsSettingsCatalog.PREFIX + "ji_afk.enabled")) rebuild();
        else if (entry.changesStructure) rebuildRows(true, false);
        else refreshValues();
    }
    private void refreshValues() {
        for (Row row : rows) {
            if (row.leaving) continue;
            if (row.entry.kind == Kind.INFO) {
                if (!row.widgets.isEmpty()) row.widgets.get(0).setTooltip(Tooltip.create(text(row.entry.value.get())));
                continue;
            }
            if (row.entry.kind == Kind.RANGE) {
                for (var widget : row.widgets) if (widget instanceof RangeSlider range) range.updateLabel();
                continue;
            }
            if (row.entry.kind == Kind.SLIDER) { for (var widget : row.widgets) if (widget instanceof SettingSlider slider) slider.refresh(); continue; }
            if (row.entry.kind == Kind.TEXT || row.widgets.isEmpty()) continue;
            row.widgets.get(0).setMessage(valueText(row.entry));
            String key = row.entry.key;
            if (key.endsWith(".spotify.connect")) row.widgets.get(0).active = !connectingSpotify;
            if (key.endsWith(".spotify.disconnect")) row.widgets.get(0).active = RelayLyricsClient.music() != null && RelayLyricsClient.music().spotifyAccountConnected();
            if (key.endsWith(".spotify.setup.reopen")) row.widgets.get(0).active = authorizationLink != null;
            if (key.endsWith(".sources.import_ttml")) row.widgets.get(0).active = !importingTtml;
        }
    }
    private String shownWebPreset;
    private java.util.UUID shownCommunityCode;

    @Override public void tick() {
        String preset = dev.relaylyrics.client.studio.LyricaStudioRuntime.hasWebPreset() ? preferences.webPresetName() : null;
        var code = preset == null ? null : preferences.webPresetCode();
        boolean changed = !java.util.Objects.equals(shownWebPreset, preset) || !java.util.Objects.equals(shownCommunityCode, code);
        shownWebPreset = preset;
        shownCommunityCode = code;
        if (isCommunityTabActive()) {
            var account = PresencePlatform.profileAccount();
            if (changed || !java.util.Objects.equals(communityOwner, account == null ? null : account.uuid())) rebuild();
        } else if (changed && (category != null ? category : renderedCategory) == Category.WORLD) {
            rebuildRows(false, false);
        }
        if (saveDelay > 0 && --saveDelay == 0) savePreferences();
        refreshValues();
    }

    @Override public void run(String action) {
        MusicService music = RelayLyricsClient.music();
        switch (action) {
            case "languages_open" -> { category = renderedCategory = Category.POPUP; snapScroll(0); closeChoice(); rebuild(); }
            case "translation_provider" -> { translationKeyDraft = ""; rebuild(); }
            case "translation_now" -> { if (music != null) music.translations().request(); }
            case "translation_key_save" -> {
                boolean saved = music != null && music.translations().saveKey(translationKeyDraft);
                if (saved) translationKeyDraft = "";
                notice = "@config.relaylyrics.translation." + (saved ? "key_saved" : "key_failed"); rebuild();
            }
            case "translation_key_remove" -> {
                boolean removed = music != null && music.translations().removeKey();
                if (removed) translationKeyDraft = "";
                notice = "@config.relaylyrics.translation." + (removed ? "key_removed" : "key_failed"); rebuild();
            }
            case "updates_check" -> { if (music != null) music.support().check(); }
            case "rhythm_clear" -> {
                var track = music == null ? null : music.snapshot();
                RhythmFiles.clearCurrent(track);
                OsuBeatmaps.clearCurrent(track);
                MusicRhythm.resetTiming();
            }
            case "rhythm_calibrate" -> calibrationStatus = MusicRhythm.startCalibration(System.nanoTime());
            case "rhythm_reset" -> {
                RelayLyricsClient.preferences().setRhythmOffset(0);
                MusicRhythm.cancelCalibration();
                MusicRhythm.resetTiming();
                calibrationStatus = "";
            }
            case "updates_review" -> UpdateIslandScreen.open(this);
            case "updates_open" -> browse(music == null ? java.net.URI.create("https://github.com/fakemaluco/lyrica-mod/releases") : music.support().releasePage());
            case "diagnostics_copy" -> { if (music != null) { copy(music.diagnosticReport()); notice = "@config.relaylyrics.support.copied"; } }
            case "bug_report" -> browse(java.net.URI.create("https://github.com/fakemaluco/lyrica-mod/issues/new"));
            case "font" -> Minecraft.getInstance().gui.setScreen(new GoogleFontScreen(this, preferences, this::fontChanged));
            case "weight" -> {
                String family = preferences.getGoogleFontFamily();
                if (!family.isEmpty()) GoogleFontManager.restore(family, preferences.getLyricsFontWeight().cssWeight(), this::fontChanged);
                fontChanged();
            }
            case "font_changed" -> fontChanged();
            case "background_style" -> { if (RelayLyricsClient.music() != null) RelayLyricsClient.music().refreshBackgroundArtwork(); }
            case "layout" -> { editing = true; rebuild(); }
            case "custom_effects" -> { category = renderedCategory = Category.POPUP; snapScroll(0); closeChoice(); rebuild(); }
            case "source" -> { if (music != null) music.syncMusicSource(); if (preferences.getMusicSource() == MusicSource.SPOTIFY_ACCOUNT) catalog.expand("spotify_account"); }
            case "spotify" -> openConnectionGroup("spotify_account");

            case "connection_auto" -> { preferences.setMusicSource(MusicSource.AUTOMATIC); if (music != null) music.syncMusicSource(); notice = "@config.relaylyrics.connection.auto.ready"; rebuild(); }
            case "spotify_connect" -> connectSpotify();
            case "spotify_disconnect" -> { if (music != null) music.disconnectSpotifyAccount(); authorizationLink = null; notice = "@config.relaylyrics.spotify.disconnected"; rebuild(); }
            case "spotify_reopen" -> { if (authorizationLink != null) browse(authorizationLink); else notice = "@config.relaylyrics.spotify.no_link"; rebuild(); }
            case "spotify_dashboard" -> browse(java.net.URI.create("https://developer.spotify.com/dashboard"));
            case "spotify_redirect" -> copy(dev.relaylyrics.client.music.SpotifyAccountClient.REDIRECT_URI);






            case "world_gemini_key_save" -> {
                if (music == null) notice = "@config.relaylyrics.world_gemini.state.offline";
                else if (music.geminiLyrics().saveKey(worldGeminiKeyDraft)) { worldGeminiKeyDraft = ""; notice = "@config.relaylyrics.world_gemini.key_saved"; }
                else notice = "@config.relaylyrics.world_gemini.state.key_invalid";
                rebuild();
            }
            case "world_gemini_key_remove" -> { worldGeminiKeyDraft = ""; if (music != null) music.geminiLyrics().removeKey(); savePreferences(); rebuild(); }
            case "world_gemini_regenerate" -> { if (music != null) music.geminiLyrics().regenerate(); }
            case "gemini_key_save" -> {
                if (music == null) notice = "@config.relaylyrics.gemini.state.offline";
                else if (music.geminiShaders().saveKey(geminiKeyDraft)) { geminiKeyDraft = ""; notice = "@config.relaylyrics.gemini.key_saved"; }
                else notice = "@config.relaylyrics.gemini.state.key_invalid";
                rebuild();
            }
            case "gemini_key_remove" -> { geminiKeyDraft = ""; if (music != null) music.geminiShaders().removeKey(); savePreferences(); rebuild(); }
            case "gemini_regenerate" -> { if (music != null) music.geminiShaders().regenerate(); }
            case "gemini_clear_cache" -> { if (music != null) music.geminiShaders().clearCache(); }
            case "spicy_get" -> browse(java.net.URI.create("https://developers.spicylyrics.org/catalog/spicy-player"));
            case "spicy_apply" -> {
                String key = spicyKeyDraft == null ? preferences.getSpicyLyricsApiKey() : spicyKeyDraft.strip();
                if (!dev.relaylyrics.client.music.SpicyLyricsApiClient.isPublishableKey(key)) notice = "@config.relaylyrics.spicy.key_invalid";
                else { preferences.setSpicyLyricsApiKey(key); savePreferences(); if (music != null) music.refreshLyricsApiKey(); notice = "@config.relaylyrics.spicy.key_saved"; }
                rebuild();
            }
            case "spicy_remove" -> { spicyKeyDraft = ""; preferences.setSpicyLyricsApiKey(""); savePreferences(); if (music != null) music.refreshLyricsApiKey(); notice = "@config.relaylyrics.spicy.key_removed"; rebuild(); }
            case "connection_setup" -> {
                if (preferences.getMusicSource() == MusicSource.AUTOMATIC || preferences.getMusicSource() == MusicSource.WINDOWS_MEDIA) {
                    catalog.expand("connection_details"); notice = "@config.relaylyrics.connection.guide." + preferences.getMusicSource().name().toLowerCase(java.util.Locale.ROOT); rebuild();
                } else run("spotify");
            }
            case "motion_artwork" -> { if (music != null) music.refreshMotionArtwork(); }
            case "lyrics_sources" -> { if (music != null) music.retryLyrics(); }
            case "import_ttml" -> importTtml(music);
            case "retry" -> { if (music != null) { music.syncMusicSource(); music.retryLyrics(); } }
            case "audio" -> { if (music != null) music.reloadReactiveAudioOutputManual(); }
            case "restore_all" -> { confirmRestore = true; rebuild(); }
            case "lyrica_studio_reset_fallback" -> { dev.relaylyrics.client.studio.LyricaStudioRuntime.resetFallback(); rebuild(); }
            case "lyrica_studio_reset_script" -> {
                studioBuffer.setText("");
                studioBufferLoaded = true;
                studioFeedback = "";
                studioFeedbackError = false;
                studioErrorLine = -1;
                dev.relaylyrics.client.studio.LyricaStudioRuntime.resetScript();
            }
            default -> throw new IllegalArgumentException("Unknown settings action: " + action);
        }
    }
    private String geminiKeyDraft = "";
    private String worldGeminiKeyDraft = "";
    private boolean probeControl;
    private boolean controlDown() {
        if (probeControl && Boolean.getBoolean("lyrica.configSelfTest")) return true;
        return dev.relaylyrics.client.PlatformInput.controlDown();
    }
    private void openConnectionGroup(String group) {
        category = renderedCategory = Category.CONNECTION; searchQuery = ""; closeChoice(); catalog.expand(group); enterPane(); rebuild();
        for (Row row : rows) if (row.entry.key.endsWith("group." + group)) { snapScroll(row.offset); positionRows(); break; }
    }
    private void copy(String value) {
        Minecraft.getInstance().keyboardHandler.setClipboard(value);
        notice = "@config.relaylyrics.connection.copied"; rebuild();
    }
    private void browse(java.net.URI link) {
        java.util.concurrent.CompletableFuture.supplyAsync(() -> dev.relaylyrics.client.ProfileReporter.openBrowser(link))
                .thenAccept(opened -> {
                    if (!opened) Minecraft.getInstance().execute(() -> copy(link.toString()));
                });
    }
    private void connectSpotify() {
        if (connectingSpotify) return;
        if (!preferences.getSpotifyClientId().matches("[A-Za-z0-9]{16,64}")) {
            catalog.expand("spotify_setup"); notice = "@config.relaylyrics.spotify.client_invalid"; rebuild(); return;
        }
        var music = RelayLyricsClient.music(); if (music == null) return;
        connectingSpotify = true; notice = "@config.relaylyrics.spotify.opening"; rebuild();
        music.connectSpotifyAccount(preferences.getSpotifyClientId()).whenComplete((link,error) -> Minecraft.getInstance().execute(() -> {
            connectingSpotify = false;
            if (error == null) { authorizationLink = link; Minecraft.getInstance().keyboardHandler.setClipboard(link.toString()); notice = "@config.relaylyrics.spotify.waiting"; }
            else notice = "@config.relaylyrics.spotify.failed";
            rebuild();
        }));
    }
    private void importTtml(MusicService music) {
        if (importingTtml) return;
        if (music == null) {
            notice = "@config.relaylyrics.sources.import_ttml.no_track";
            rebuild();
            return;
        }
        importingTtml = true;
        var client = Minecraft.getInstance();
        music.importTtml(I18n.get("config.relaylyrics.sources.import_ttml"))
                .whenComplete((result, error) -> client.execute(() -> {
                    importingTtml = false;
                    if (client.gui.screen() != this || result == MusicService.TtmlImportResult.CANCELLED) return;
                    String status = error == null ? result.name().toLowerCase(Locale.ROOT) : "failed";
                    notice = "@config.relaylyrics.sources.import_ttml." + status;
                    rebuild();
                }));
    }

    @Override public void input(String name, String value) { if (name.equals("translation_key")) translationKeyDraft = value; else if (name.equals("spicy_key")) spicyKeyDraft = value; else if (name.equals("gemini_key")) geminiKeyDraft = value; else if (name.equals("world_gemini_key")) worldGeminiKeyDraft = value; }
    private void fontChanged() {
        if (RelayLyricsClient.overlay() != null) RelayLyricsClient.overlay().fontChanged();
    }
    @Override public String status(String name) {
        if (name.equals("lyrica_studio_status")) {
            var st = dev.relaylyrics.client.studio.LyricaStudioRuntime.engine().status(preferences.isLyricaStudioEnabled());
            if (!st.enabled()) return "@config.relaylyrics.lyrica_studio.state.inactive";
            if (st.fallbackActive()) return Component.translatable("config.relaylyrics.lyrica_studio.state.fallback", st.lastError()).getString();
            return "@config.relaylyrics.lyrica_studio.state.active";
        }
        if (name.equals("lyrica_studio_pipeline")) {
            var st = dev.relaylyrics.client.studio.LyricaStudioRuntime.engine().status(preferences.isLyricaStudioEnabled());
            return Component.translatable("config.relaylyrics.lyrica_studio.state.pipeline",
                    st.positioningRules(), st.compositionRules(), st.animationRules(), st.stylingRules()).getString();
        }
        if (name.equals("lyrica_studio_fallback")) {
            var st = dev.relaylyrics.client.studio.LyricaStudioRuntime.engine().status(preferences.isLyricaStudioEnabled());
            return st.lastError().isEmpty() ? "@config.relaylyrics.lyrica_studio.state.fallback_ok" : st.lastError();
        }
        if (name.equals("ji_afk")) return dev.relaylyrics.client.compat.JiAfkRhythm.status();
        if (name.equals("rhythm")) {
            if (MusicRhythm.calibrating()) return Component.translatable("lyrica.rhythm.calibrate_progress",
                    MusicRhythm.calibrationTaps()).getString();
            if (!calibrationStatus.isEmpty()) return "@" + calibrationStatus;
            return MusicRhythm.status(System.nanoTime());
        }
        if (name.equals("update_available")) return RelayLyricsClient.music() == null ? "" : RelayLyricsClient.music().support().availableVersion();
        if (name.equals("translation_key_input")) return translationKeyDraft;
        if (name.equals("translation_key_status")) return "@config.relaylyrics.translation." +
                (RelayLyricsClient.music() != null && RelayLyricsClient.music().translations().keyConfigured() ? "key_configured" : "key_missing");
        if (name.equals("translation")) return "@config.relaylyrics.translation.state." +
                (RelayLyricsClient.music() == null ? "idle" : RelayLyricsClient.music().translations().status());
        if (name.equals("updates")) {
            var service = RelayLyricsClient.music();
            if (service == null) return "@config.relaylyrics.updates.state.idle";
            String key = "config.relaylyrics.updates.state." + service.support().status();
            return net.minecraft.network.chat.Component.translatable(key, service.support().availableVersion()).getString();
        }

        if (name.equals("world_gemini_key_input")) return worldGeminiKeyDraft;
        if (name.equals("world_gemini_key_status")) return "@config.relaylyrics.gemini." +
                (RelayLyricsClient.music() != null && RelayLyricsClient.music().geminiLyrics().keyConfigured() ? "key_configured" : "key_missing");
        if (name.equals("world_gemini_status")) return "@config.relaylyrics.world_gemini.state." +
                (RelayLyricsClient.music() == null ? "offline" : RelayLyricsClient.music().geminiLyrics().status());
        if (name.equals("gemini_key_input")) return geminiKeyDraft;
        if (name.equals("gemini_key_status")) return "@config.relaylyrics.gemini." +
                (RelayLyricsClient.music() != null && RelayLyricsClient.music().geminiShaders().keyConfigured() ? "key_configured" : "key_missing");
        if (name.equals("gemini_status")) return "@config.relaylyrics.gemini.state." +
                (RelayLyricsClient.music() == null ? "offline" : RelayLyricsClient.music().geminiShaders().status());
        if (name.equals("gemini_design")) {
            var music = RelayLyricsClient.music();
            return music == null || music.geminiShaders().shaderName().isBlank() ? "—"
                    : music.geminiShaders().shaderName() + " · " + music.geminiShaders().shaderDescription();
        }
        if (name.equals("spicy_key_input")) return spicyKeyDraft == null ? preferences.getSpicyLyricsApiKey() : spicyKeyDraft;
        if (name.equals("spicy_status")) return dev.relaylyrics.client.music.SpicyLyricsApiClient.configuredKey(preferences.getSpicyLyricsApiKey()).isBlank()
                ? "@config.relaylyrics.spicy.key_missing" : "@config.relaylyrics.spicy.key_configured";
        if (name.equals("spotify_status")) return connectingSpotify ? "@config.relaylyrics.spotify.opening" : RelayLyricsClient.music() == null ? "@config.relaylyrics.offline" : RelayLyricsClient.music().spotifyAccountConnected() ? "@config.relaylyrics.connected" : RelayLyricsClient.music().spotifyAccountStatus();

        if (name.equals("music_presence")) return "@config.relaylyrics.music_presence.status." + dev.relaylyrics.client.MusicPresence.statusKey();
        MusicService music = RelayLyricsClient.music();
        if (music == null) return "@config.relaylyrics.offline";
        var playback = music.snapshot();
        return switch (name) {
            case "connection" -> RelayLyricsClient.disabledByRelay() ? "@config.relaylyrics.managed_by_relay"
                    : preferences.getMusicSource() == MusicSource.SPOTIFY_ACCOUNT
                    || preferences.getMusicSource() == MusicSource.AUTOMATIC && !music.bridgeAlive() && music.spotifyAccountConnected()
                    ? music.spotifyAccountStatus()
                    : (music.bridgeAlive() || music.spotifyAccountConnected())
                    ? "@config.relaylyrics.connected" : "@config.relaylyrics.needs_setup";
            case "method" -> "@config.relaylyrics.connection.method." + music.playbackMethod();
            case "sources" -> music.lyricsSourceDiagnostics();
            case "motion_artwork" -> music.motionArtworkStatus();
            case "device" -> playback.deviceName();
            case "playback" -> playback.title() == null || playback.title().equals("Nothing playing")
                    ? "@config.relaylyrics.waiting_music" : playback.title() + " — " + playback.artist();
            case "lyrics" -> music.lyricsStatusDetail();
            case "track" -> playback.spotifyUri();
            case "match" -> music.spotifyTrackMatchStatus();
            default -> "";
        };
    }

    private void drawCurrentSong(GuiGraphicsExtractor context, int x, int y, int w, int h) {
        var overlay = RelayLyricsClient.overlay();
        if (overlay != null && overlay.hasCurrentSong()) {
            // Share the playing song, clock, artwork and prepared effects. Settings
            // never create fake playback or own the live renderer's resources.
            overlay.renderCurrentSongPreview(context, x, y, w, h, preferences);
        } else {
            drawBorder(context, x, y, w, h, 0x446F7F96);
            int lineY = y + h / 2 - 10;
            for (var line : font.split(Component.translatable("config.relaylyrics.current_song.empty"), w - 24)) {
                context.text(font, line, x + (w - font.width(line)) / 2, lineY, 0xFFBEC9DA); lineY += 12;
            }
        }
    }


    private void drawCards(GuiGraphicsExtractor context, int mouseX, int mouseY) {
        int railLeft = menuRight() ? width - railCurrentWidth : 0;
        int railRight = menuRight() ? width : railCurrentWidth;
        boolean insideRail = mouseX >= railLeft && mouseX < railRight;
        boolean pointerInList = !closing && !insideRail && mouseX >= rowLeft
                && mouseX < rowLeft + rowWidth && mouseY >= listTop && mouseY < listBottom;
        for (int start = 0; start < rows.size();) {
            int end = start + 1;
            Row first = rows.get(start);
            while (end < rows.size() && rows.get(end).entry.section.equals(first.entry.section)) end++;
            Row last = rows.get(end-1);
            int top = rowTop(first) + first.inset, bottom = rowBottom(last);
            paintAlpha = modalAlpha * paneAlpha;
            if (bottom > listTop && top < listBottom && bottom > top) {
                RoundedGui.smoothFill(context, rowLeft, top, rowWidth, bottom - top, 10, ink(CARD));
                RoundedGui.smoothOutline(context, rowLeft, top, rowWidth, bottom - top, 10, ink(CARD_BORDER));
                for (int i = start; i < end; i++) {
                    Row row = rows.get(i);
                    paintAlpha = modalAlpha * paneAlpha * row.opacity;
                    int rTop = rowTop(row) + (i == start ? row.inset : 0);
                    int rBottom = rowBottom(row);
                    if (pointerInList && !row.leaving && row.entry.kind != Kind.INFO
                            && mouseY >= Math.max(listTop, rTop) && mouseY < Math.min(listBottom, rBottom)) {
                        int hTop = rTop + 2, hHeight = Math.max(0, rBottom - rTop - 4);
                        if (hHeight > 4) RoundedGui.smoothFill(context, rowLeft + 2, hTop, rowWidth - 4, hHeight, 8, ink(ROW_HOVER));
                    }
                    if (i > start) {
                        int y = rowTop(row);
                        if (row.entry.kind != Kind.GROUP && y >= listTop && y < listBottom)
                            context.fill(rowLeft + 10, y, rowLeft + rowWidth - 10, y + 1, ink(CARD_DIVIDER));
                    }
                }
            }
            if (!first.caption.isEmpty()) {
                paintAlpha = modalAlpha * paneAlpha * first.opacity;
                drawUi(context, Component.translatable(first.caption), rowLeft + 6,
                        textY(rowTop(first) + first.inset - 9.0, .80), 0xFFD0CCD7, .80, true);
            }
            start = end;
        }
        paintAlpha = modalAlpha * paneAlpha;
    }
    private void drawPopup(GuiGraphicsExtractor context) {
        var overlay = RelayLyricsClient.overlay();
        if (overlay == null) return;
        previewBounds = overlay.popupBoundsSnapshot(viewportWidth, viewportHeight);
        GuiTransform.push(context);
        double density = PlatformTextures.beginUiScale(1 / uiScale);
        try {
            GuiTransform.scale(context, (float) (1 / uiScale), (float) (1 / uiScale));
            overlay.renderSettingsPreview(context, viewportWidth, viewportHeight, preferences);
        } finally {
            PlatformTextures.endUiScale(density);
            GuiTransform.pop(context);
        }
    }

    /** Draw the plate before native widgets, including on versions where Screen renders its own background. */
    @Override public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        // Newer Minecraft versions ask for the background before this screen's render pass.
        // Compose the plate explicitly after the live preview and dim layer instead.
        if (!drawingPanel || peeking || editing) return;
        paintAlpha = modalAlpha;
        if (paintAlpha <= 0) return;
        if (bridgePrompt) { drawBridgePrompt(context); return; }
        if (colorEntry != null) { drawColorEditor(context); return; }
        if (panelSlide <= 0.005) return;
        paintAlpha = modalAlpha * Math.clamp(panelSlide * 1.35, 0, 1);
        RoundedGui.smoothFill(context, menuRight() ? paneX : paneX - 14, modalY - 1, paneWidth + 14, modalHeight + 2, 14, ink(PANEL));
        paintAlpha = modalAlpha * paneAlpha * Math.clamp(panelSlide * 1.35, 0, 1);
        Category headerCat = category != null ? category : renderedCategory;
        int headerY = modalHeight < 250 ? 6 : 11;
        String headerKey = searchQuery.isBlank() && headerCat != null ? headerCat.key : "config.relaylyrics.settings.search";
        drawUi(context, Component.translatable(headerKey),
                rowLeft, textY(headerY + 10, 1.15), INK, 1.15, true);
        paintAlpha = modalAlpha * Math.clamp(panelSlide * 1.35, 0, 1);
        context.fill(paneX + 1, studioCardTop - 6, paneX + paneWidth - 1, studioCardTop - 5, ink(0x18FFFFFF));
        if (confirmRestore) {
            int y = modalY + 92;
            for (var line : font.split(ui(Component.translatable("config.relaylyrics.defaults.confirm")), Math.max(90, rowWidth))) {
                drawOrdered(context, line, rowLeft, y, INK, 1); y += 18;
            }
            return;
        }
        if (isCommunityTabActive()) {
            drawCommunity(context, mouseX, mouseY);
            return;
        }
        if (isStudioTabActive()) {
            drawStudioEditor(context);
        }
        paintAlpha = modalAlpha * paneAlpha;
        GuiTransform.enableScissor(context, rowLeft, listTop, rowLeft + rowWidth, listBottom);
        drawCards(context, mouseX, mouseY);
        for (int index = 0; index < rows.size(); index++) {
            paintAlpha = modalAlpha * paneAlpha * rows.get(index).opacity;
            if (paintAlpha <= 0) continue;
            Row row = rows.get(index);
            int top = contentTop(row);
            if (top + row.height < listTop || top > listBottom) continue;
            int clipTop = Math.clamp(rowTop(row)+row.inset,listTop,listBottom);
            GuiTransform.enableScissor(context,rowLeft,clipTop,rowLeft+rowWidth,Math.clamp(rowBottom(row),clipTop,listBottom));
            var titleLines = font.split(ui(Component.translatable(row.entry.key)), (int) (row.labelWidth / .86));
            var detailLines = row.detail.isBlank() ? java.util.List.<net.minecraft.util.FormattedCharSequence>of()
                    : font.split(ui(Component.literal(row.detail)), (int) (row.labelWidth / .74));
            int detailCount = Math.min(2, detailLines.size());
            var infoLines = row.entry.kind == Kind.INFO
                    ? font.split(ui(text(row.entry.value.get())), (int) ((rowWidth - 20) / .74))
                    : java.util.List.<net.minecraft.util.FormattedCharSequence>of();
            int infoCount = Math.min(2, infoLines.size());
            int titleColor = row.entry.kind == Kind.GROUP ? 0xFFE4E4EC : INK;
            if (titleLines.size() == 1 && detailCount == 0 && infoCount == 0 && !row.below) {
                drawOrdered(context, titleLines.get(0), rowLeft + 10, textY(top + row.baseHeight / 2.0, .86), titleColor, .86);
            } else {
                int textBlockH = Math.max(11, titleLines.size() * 11)
                        + (detailCount == 0 ? 0 : 2 + detailCount * 9)
                        + (infoCount == 0 ? 0 : 4 + infoCount * 10);
                double lineCenter = row.below ? top + 11.5 : top + (row.baseHeight - textBlockH) / 2.0 + 5.5;
                for (var line : titleLines) {
                    drawOrdered(context, line, rowLeft + 10, textY(lineCenter, .86), titleColor, .86);
                    lineCenter += 11;
                }
                if (detailCount > 0) {
                    lineCenter += 2;
                    for (int c = 0; c < detailCount; c++) {
                        drawOrdered(context, detailLines.get(c), rowLeft + 10, textY(lineCenter, .74), TERTIARY, .74);
                        lineCenter += 9;
                    }
                }
                if (infoCount > 0) {
                    lineCenter += 4;
                    for (int c = 0; c < infoCount; c++) {
                        drawOrdered(context, infoLines.get(c), rowLeft + 10, textY(lineCenter, .74), MUTED, .74);
                        lineCenter += 10;
                    }
                }
            }
            context.disableScissor();
        }
        paintAlpha = modalAlpha * paneAlpha;
        if (rows.isEmpty()) drawUi(context, Component.translatable("config.relaylyrics.settings.empty"), rowLeft + 10, listTop + 16, MUTED, .86, false);
        context.disableScissor();
        paintAlpha = modalAlpha;
        if (maxScroll() > 0) {
            int thumb = scrollbarThumb(), y = scrollbarThumbY();
            boolean hot = scrollbarDragging || overScrollbar(mouseX, mouseY);
            RoundedGui.smoothFill(context, rowLeft + rowWidth + (hot ? 6 : 7), y, hot ? 5 : 3, thumb, hot ? 2 : 1,
                    ink(hot ? ACCENT : 0xFF3B3B4A));
        }
        if (!notice.isEmpty()) {
            GuiTransform.enableScissor(context, rowLeft, listBottom + 5, modalX + modalWidth - 15, modalY + modalHeight - 6);
            int y = listBottom + 10;
            for (var line : font.split(ui(text(notice)), rowWidth)) {
                drawOrdered(context, line, rowLeft, y, MUTED, .85); y += 13;
            }
            context.disableScissor();
        }
    }
    @Override public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        GuiTransform.push(context); GuiTransform.scale(context, (float) uiScale, (float) uiScale);
        double oldDensity = PlatformTextures.beginUiScale(uiScale);
        try {
            frameNanos = now();
            int scrollLimit = maxScroll();
            scrollTarget = Math.clamp(scrollTarget, 0, scrollLimit);
            if (!motionEnabled() || scrollbarDragging || probeTime != Long.MIN_VALUE) {
                scrollPos = scrollTarget;
            } else {
                double dt = lastScrollNanos == 0 ? 0.016 : Math.clamp((frameNanos - lastScrollNanos) / 1_000_000_000.0, 0.001, 0.05);
                scrollPos += (scrollTarget - scrollPos) * (1.0 - Math.exp(-dt * 18.0));
                if (Math.abs(scrollTarget - scrollPos) < 0.25) scrollPos = scrollTarget;
            }
            lastScrollNanos = frameNanos;
            scroll = (int) Math.round(scrollPos);
            updateRowMotion();
            double drawer = editing || peeking || bridgePrompt || colorEntry != null || confirmRestore
                    ? 1 : drawerMotion.to((closing || swappingSide) ? 0 : 1,
                    swappingSide ? 175 : closing ? 200 : 260,
                    SettingsMotion.Curve.OUT, frameNanos, motionEnabled());
            if (closing && drawer <= 0.005) {
                if (!editing) drawPopup(context);
                finishClose();
                return;
            }
            if (swappingSide && drawer <= 0.01) {
                swappingSide = false;
                preferences.setSettingsMenuRight(!preferences.isSettingsMenuRight());
                savePreferences();
                railMotion.snap(0);
                railCurrentWidth = sidebarWidth;
                railVisibleWidth = 0;
                drawerMotion.snap(0);
                panelSlideMotion.snap(0);
                rebuild();
                drawer = 0;
            }
            boolean hasPane = !swappingSide && (category != null || !searchQuery.isBlank());
            panelSlide = editing || peeking || bridgePrompt || colorEntry != null || confirmRestore
                    ? 1 : panelSlideMotion.to(hasPane ? 1 : 0, swappingSide ? 150 : hasPane ? 310 : 220,
                    SettingsMotion.Curve.OUT, frameNanos, motionEnabled());
            modalAlpha = editing || peeking ? 1 : Math.clamp(drawer * 1.45, 0, 1);
            paneAlpha = paneMotion.to(1, SettingsMotion.PANE, SettingsMotion.Curve.OUT, frameNanos, motionEnabled());
            modalScale = 1;
            float drawerSlideX = editing || peeking || bridgePrompt || colorEntry != null || confirmRestore
                    ? 0f : (float) ((menuRight() ? 1 : -1) * (sidebarWidth + 14) * (1.0 - drawer));
            mouseX = (int) Math.round(pointerX(mouseX));
            mouseY = (int) Math.round(pointerY(mouseY));
            if (probeMouseX >= 0) { mouseX = probeMouseX; mouseY = probeMouseY; }

            if (!editing) drawPopup(context);
            GuiTransform.nextLayer(context);
            if (!peeking && (bridgePrompt || colorEntry != null || confirmRestore))
                context.fill(0, 0, width, height, SettingsMotion.opacity(0x66000000, modalAlpha));
            GuiTransform.nextLayer(context);
            GuiTransform.push(context);
            try {
                if (Math.abs(drawerSlideX) > 0.05f) {
                    GuiTransform.translate(context, drawerSlideX, 0f);
                }
                if (bridgePrompt || colorEntry != null || confirmRestore) {
                    drawingPanel = true;
                    try { extractBackground(context, mouseX, mouseY, delta); } finally { drawingPanel = false; }
                    GuiTransform.nextLayer(context);
                    renderVanillaScreen(context, mouseX, mouseY, delta);
                } else if (!peeking && !editing && panelSlide > 0.005) {
                    float paneShift = (float) ((menuRight() ? 1 : -1) * (paneWidth + 8) * (1.0 - panelSlide));
                    int scissorL = menuRight() ? modalX - 2 : paneX;
                    int scissorR = menuRight() ? paneX + paneWidth : modalX + modalWidth + 2;
                    GuiTransform.enableScissor(context, scissorL, modalY, scissorR, modalY + modalHeight);
                    GuiTransform.push(context);
                    try {
                        if (Math.abs(paneShift) > 0.05f) GuiTransform.translate(context, paneShift, 0f);
                        drawingPanel = true;
                        try { extractBackground(context, mouseX, mouseY, delta); } finally { drawingPanel = false; }
                        GuiTransform.nextLayer(context);
                        renderVanillaScreen(context, mouseX, mouseY, delta);
                        drawChoiceCapsule(context, mouseX, mouseY);
                    } finally {
                        GuiTransform.pop(context);
                        context.disableScissor();
                    }
                }
                if (!peeking && !editing && !bridgePrompt && colorEntry == null && !confirmRestore) {
                    drawNavigationRail(context, mouseX, mouseY);
                } else {
                    closeChoice();
                    railCurrentWidth = sidebarWidth;
                    railVisibleWidth = 0;
                    railMotion.snap(0);
                }
            } finally { GuiTransform.pop(context); }
            paintAlpha = 1;
            if (peeking) return;
            if (editing) {
                drawCurrentSong(context, editX, editY, editSurfaceWidth(), editHeight);
                drawBorder(context, editX - 1, editY - 1, editSurfaceWidth() + 2, editHeight + 2, 0xFFF4F4F5);
                if (dragging && GuiTransform.shiftDown() && editorGuides != null
                        && editX == editorGuides.bounds().x() && editY == editorGuides.bounds().y())
                    PopupAlignmentGuides.draw(context, font, editorGuides, width, height);
                context.fill(editX + editSurfaceWidth() - 12, editY + editHeight - 12, editX + editSurfaceWidth(), editY + editHeight, ink(0xFFF4F4F5));
                if (height >= 240) {
                    var lines = font.split(ui(Component.translatable("config.relaylyrics.adjust_layout.hint")), width - 40);
                    int y = height - 56 - lines.size() * 13;
                    for (var line : lines) { context.text(font, line, 20, y, textInk(INK)); y += 13; }
                }
            }
        } finally {
            try { GuiTransform.finishUiDraw(context, mouseX, mouseY, delta); }
            finally { PlatformTextures.endUiScale(oldDensity); GuiTransform.pop(context); }
        }
    }
    private PanelButton findChoiceTrigger() {
        if (openChoiceEntry == null) return null;
        for (Row row : rows) {
            if (!row.leaving && row.entry.key.equals(openChoiceEntry.key) && !row.widgets.isEmpty()
                    && row.widgets.getFirst() instanceof PanelButton button && button.visible) {
                return button;
            }
        }
        return null;
    }

    private void drawChoiceCapsule(GuiGraphicsExtractor context, int mouseX, int mouseY) {
        if (openChoiceEntry == null) return;
        PanelButton trigger = findChoiceTrigger();
        if (trigger == null) { openChoiceEntry = null; choiceClosing = false; expandedChoice = ""; return; }
        double open = choiceMotion.to(choiceClosing ? 0 : 1, choiceClosing ? 140 : 185, SettingsMotion.Curve.OUT, frameNanos, motionEnabled());
        if (choiceClosing && open <= 0.01) {
            openChoiceEntry = null;
            choiceClosing = false;
            choiceScroll = 0;
            choiceMaxScroll = 0;
            return;
        }
        int count = openChoiceEntry.options.size();
        int visible = Math.min(count, 7);
        int fullH = CHOICE_PAD * 2 + visible * CHOICE_ITEM_H;
        choiceMaxScroll = Math.max(0, count * CHOICE_ITEM_H - visible * CHOICE_ITEM_H);
        choiceScroll = Math.clamp(choiceScroll, 0, choiceMaxScroll);
        int maxOptW = 0;
        for (String opt : openChoiceEntry.options) {
            maxOptW = Math.max(maxOptW, (int) Math.ceil(font.width(ui(text(opt))) * .80));
        }
        choiceBoxW = Math.clamp(Math.max(trigger.getWidth(), maxOptW + 30), 116, Math.max(116, paneWidth - 16));
        choiceBoxX = Math.clamp(trigger.getX() + trigger.getWidth() - choiceBoxW,
                paneX + 8, paneX + paneWidth - choiceBoxW - 10);
        int spaceBelow = modalHeight - (trigger.getY() + trigger.getHeight() + 4) - 10;
        boolean flipUp = spaceBelow < fullH && trigger.getY() - 4 - 10 > spaceBelow;
        choiceBoxH = Math.max(12, (int) Math.round(fullH * open));
        choiceBoxY = flipUp ? Math.max(8, trigger.getY() - 4 - choiceBoxH) : trigger.getY() + trigger.getHeight() + 4;

        GuiTransform.nextLayer(context);
        paintAlpha = modalAlpha * Math.clamp(open * 1.25, 0, 1);
        RoundedGui.smoothFill(context, choiceBoxX - 2, choiceBoxY + 3, choiceBoxW + 4, choiceBoxH + 2, 13,
                SettingsMotion.opacity(0x5A000000, open * modalAlpha));
        RoundedGui.smoothFill(context, choiceBoxX, choiceBoxY, choiceBoxW, choiceBoxH, 11, ink(0xF514141B));
        RoundedGui.smoothOutline(context, choiceBoxX, choiceBoxY, choiceBoxW, choiceBoxH, 11, ink(0x388B7CF6));

        if (choiceBoxH > CHOICE_PAD * 2 + 4) {
            int listTopY = choiceBoxY + CHOICE_PAD;
            int listBottomY = choiceBoxY + choiceBoxH - CHOICE_PAD;
            GuiTransform.enableScissor(context, choiceBoxX + 1, listTopY, choiceBoxX + choiceBoxW - 1, listBottomY);
            try {
                int selectedIdx = openChoiceEntry.selected.getAsInt();
                for (int i = 0; i < count; i++) {
                    int oy = listTopY + i * CHOICE_ITEM_H - choiceScroll;
                    int oh = CHOICE_ITEM_H - 2;
                    if (oy + oh < listTopY || oy > listBottomY) continue;
                    int ox = choiceBoxX + CHOICE_PAD, ow = choiceBoxW - CHOICE_PAD * 2;
                    boolean isSel = i == selectedIdx;
                    boolean isHot = !choiceClosing && mouseX >= ox && mouseX < ox + ow && mouseY >= Math.max(listTopY, oy) && mouseY < Math.min(listBottomY, oy + oh);
                    paintAlpha = modalAlpha * open;
                    if (isSel) {
                        RoundedGui.smoothFill(context, ox, oy, ow, oh, 9, ink(0xFF1E1A2E));
                        RoundedGui.smoothOutline(context, ox, oy, ow, oh, 9, ink(ACCENT_LIGHT));
                    } else if (isHot) {
                        RoundedGui.smoothFill(context, ox, oy, ow, oh, 9, ink(0xFF221F30));
                    }
                    Component optLabel = ui(text(openChoiceEntry.options.get(i)));
                    String trimmed = font.substrByWidth(optLabel, Math.max(20, ow - 24)).getString();
                    drawUi(context, Component.literal(trimmed), ox + 8, textY(oy + oh / 2.0, .80),
                            isSel ? 0xFFFFFFFF : isHot ? INK : MUTED, .80, isSel);
                    if (isSel) {
                        SettingsTypography.icon(context, "check", ox + ow - 16, oy + (oh - 9) / 2, 9, ink(ACCENT_LIGHT));
                    }
                }
            } finally {
                context.disableScissor();
                paintAlpha = modalAlpha;
            }
        }
    }

    private void openProfileOnSite() {
        if (profileCard != null && profileCard.exists()) {
            browse(java.net.URI.create(profileCard.profileUrl()));
            return;
        }
        if (profileAccount != null) {
            if (profileCard != null && !profileCard.exists()) {
                dev.relaylyrics.client.ProfileReporter.open(profileAccount);
                return;
            }
            browse(java.net.URI.create("https://lyrica.fakiz.dev/" + profileAccount.name()));
            return;
        }
        browse(java.net.URI.create("https://lyrica.fakiz.dev/"));
    }

    private void toggleMenuSide() {
        if (swappingSide || closing) return;
        closeChoice();
        setFocused(null);
        if (!motionEnabled() || probeTime != Long.MIN_VALUE) {
            preferences.setSettingsMenuRight(!preferences.isSettingsMenuRight());
            savePreferences();
            railMotion.snap(0);
            railCurrentWidth = sidebarWidth;
            railVisibleWidth = 0;
            rebuild();
            return;
        }
        swappingSide = true;
    }

    private void openDiscord() {
        browse(java.net.URI.create("https://discord.gg/nXeqfAqPzn"));
    }

    private void openWebsite() {
        browse(java.net.URI.create("https://lyrica.fakiz.dev/"));
    }

    private int railExpandedWidth(String primary, String handle, String brand) {
        int maxText = 0;
        for (PanelButton tab : navigation) {
            maxText = Math.max(maxText, (int) Math.ceil(font.width(bold(tab.getMessage())) * .92));
        }
        if (discordButton != null) {
            maxText = Math.max(maxText, (int) Math.ceil(font.width(bold(discordButton.getMessage())) * .86));
        }
        if (swapSideButton != null) {
            maxText = Math.max(maxText, (int) Math.ceil(font.width(bold(swapSideButton.getMessage())) * .86));
        }
        maxText = Math.max(maxText, (int) Math.ceil(font.width(bold(Component.literal(primary))) * .88));
        if (!handle.isEmpty()) {
            maxText = Math.max(maxText, (int) Math.ceil(font.width(ui(Component.literal(handle))) * .72));
        }
        maxText = Math.max(maxText, (int) Math.ceil(font.width(bold(Component.literal(brand))) * .86));
        int desired = sidebarWidth + maxText + 22;
        int minW = Math.min(Math.max(sidebarWidth + 88, 152), Math.max(sidebarWidth, modalWidth - 16));
        int maxW = Math.min(212, Math.max(minW, modalWidth - 16));
        return Math.clamp(desired, minW, maxW);
    }

    private void drawRailUtilityButton(GuiGraphicsExtractor context, PanelButton btn, String iconName, boolean over,
                                       int railLeft, int railBaseX, double labelAlpha, int textSlide, boolean right, boolean active) {
        if (btn == null) return;
        int by = btn.getY(), bh = btn.getHeight();
        int sidePad = Math.max(6, (sidebarWidth - bh) / 2);
        int pillX = railLeft + sidePad;
        int pillW = Math.max(bh, railCurrentWidth - sidePad * 2);
        double hover = btn.motion.hover.to(active ? 1 : over && lastPointerY >= by && lastPointerY < by + bh ? 1 : 0,
                SettingsMotion.FAST, SettingsMotion.Curve.STANDARD, frameNanos, motionEnabled());
        if (active) {
            RoundedGui.smoothFill(context, pillX, by, pillW, bh, bh / 2, ink(PILL_ACTIVE));
            RoundedGui.smoothOutline(context, pillX, by, pillW, bh, bh / 2, ink(PILL_ACTIVE_OUTLINE));
        } else if (hover > 0.01) {
            RoundedGui.smoothFill(context, pillX, by, pillW, bh, bh / 2, ink(SettingsMotion.opacity(PILL_HOVER, hover)));
            RoundedGui.smoothOutline(context, pillX, by, pillW, bh, bh / 2, ink(SettingsMotion.opacity(PILL_HOVER_OUTLINE, hover)));
        }
        int iconSize = Math.min(13, Math.max(10, bh - 9));
        int iconX = railBaseX + (sidebarWidth - iconSize) / 2;
        int iconY = by + (bh - iconSize) / 2;
        int fg = active ? PILL_ACTIVE_INK : SettingsMotion.mix(MUTED, INK, hover);
        SettingsTypography.icon(context, iconName, iconX, iconY, iconSize, ink(fg));
        if (labelAlpha > 0.01 && railCurrentWidth > sidebarWidth + 6) {
            int clipLeft = right ? railLeft + 8 : railBaseX + sidebarWidth;
            int clipRight = right ? railBaseX - 2 : railLeft + railCurrentWidth - 8;
            if (clipRight > clipLeft) {
                GuiTransform.enableScissor(context, clipLeft, by, clipRight, by + bh);
                try {
                    paintAlpha = modalAlpha * labelAlpha;

                    drawFooterLabel(context, btn.getMessage(), clipLeft, clipRight, by + bh / 2.0, .84, fg, active, textSlide, right);
                } finally {
                    context.disableScissor();
                    paintAlpha = modalAlpha;
                }
            }
        }
    }
    private void drawFooterLabel(GuiGraphicsExtractor context, Component label, int left, int rightEdge, double centerY,
                                 double scale, int color, boolean strong, int slide, boolean right) {
        var styled = strong ? bold(label) : ui(label);
        int available = (int) ((rightEdge - left - 4) / scale);
        if (available <= 0) return;
        String trimmed = font.substrByWidth(styled, available).getString();
        var text = Component.literal(trimmed);
        int width = (int) Math.ceil(font.width(strong ? bold(text) : ui(text)) * scale);
        int x = right ? rightEdge - 2 - width + slide : left + 2 - slide;
        drawUi(context, text, x, textY(centerY, scale), color, scale, strong);
    }
    private int lastPointerY;

    private void drawNavigationRail(GuiGraphicsExtractor context, int mouseX, int mouseY) {
        lastPointerY = mouseY;
        boolean right = menuRight();
        String primary = profilePrimaryName();
        String handle = profileHandle();
        String brand = brandTitle();
        int expandedWidth = railExpandedWidth(primary, handle, brand);
        int hitWidth = Math.max(sidebarWidth, railCurrentWidth);
        int railHitLeft = right ? width - hitWidth : 0;
        int railHitRight = right ? width : hitWidth;
        boolean over = !closing && !swappingSide && mouseX >= railHitLeft && mouseX < railHitRight
                && mouseY >= modalY && mouseY < modalY + modalHeight;
        double reveal = railMotion.to(over ? 1 : 0, SettingsMotion.EXPAND,
                SettingsMotion.Curve.OUT, frameNanos, motionEnabled());
        railCurrentWidth = (int) Math.round(sidebarWidth + (expandedWidth - sidebarWidth) * reveal);
        railVisibleWidth = Math.max(0, railCurrentWidth - sidebarWidth);
        double labelAlpha = Math.clamp((reveal - 0.12) / 0.88, 0, 1);
        int textSlide = (int) Math.round(6 * (1 - reveal));
        int railLeft = right ? width - railCurrentWidth : 0;
        int railRight = right ? width : railCurrentWidth;
        int railBaseX = right ? width - sidebarWidth : 0;

        GuiTransform.nextLayer(context);
        paintAlpha = modalAlpha;
        if (reveal > 0.01) {
            if (right) {
                context.fill(railLeft - 3, modalY, railLeft, modalY + modalHeight, SettingsMotion.opacity(0x42000000, reveal * modalAlpha));
                context.fill(railLeft - 7, modalY, railLeft - 3, modalY + modalHeight, SettingsMotion.opacity(0x22000000, reveal * modalAlpha));
                context.fill(railLeft - 12, modalY, railLeft - 7, modalY + modalHeight, SettingsMotion.opacity(0x0D000000, reveal * modalAlpha));
            } else {
                context.fill(railRight, modalY, railRight + 3, modalY + modalHeight, SettingsMotion.opacity(0x42000000, reveal * modalAlpha));
                context.fill(railRight + 3, modalY, railRight + 7, modalY + modalHeight, SettingsMotion.opacity(0x22000000, reveal * modalAlpha));
                context.fill(railRight + 7, modalY, railRight + 12, modalY + modalHeight, SettingsMotion.opacity(0x0D000000, reveal * modalAlpha));
            }
        }
        context.fill(railLeft, modalY, railRight, modalY + modalHeight, ink(RAIL));

        PanelButton activeTab = null;
        for (PanelButton tab : navigation) {
            if (tab.selected) { activeTab = tab; break; }
        }
        double indicatorAlpha = navVisibleTween.to(activeTab != null ? 1 : 0, SettingsMotion.FAST,
                SettingsMotion.Curve.OUT, frameNanos, motionEnabled());
        if (activeTab != null) {
            int targetTop = activeTab.getY();
            int targetBottom = targetTop + activeTab.getHeight();
            if (navIndicatorTargetTop < 0 || !motionEnabled()) {
                navTopTween.snap(targetTop);
                navBottomTween.snap(targetBottom);
                navIndicatorTargetTop = targetTop;
                navIndicatorTargetBottom = targetBottom;
            } else if (targetTop != navIndicatorTargetTop || targetBottom != navIndicatorTargetBottom) {
                boolean movingDown = targetTop > navIndicatorTargetTop;
                navTopTween.to(targetTop, movingDown ? 280 : 145,
                        movingDown ? SettingsMotion.Curve.STANDARD : SettingsMotion.Curve.OUT, frameNanos, true);
                navBottomTween.to(targetBottom, movingDown ? 145 : 280,
                        movingDown ? SettingsMotion.Curve.OUT : SettingsMotion.Curve.STANDARD, frameNanos, true);
                navIndicatorTargetTop = targetTop;
                navIndicatorTargetBottom = targetBottom;
            }
        }

        // First pass: hover circles/pills for unselected tabs (completely transparent at rest).
        for (PanelButton tab : navigation) {
            int by = tab.getY(), bh = tab.getHeight();
            int sidePad = Math.max(4, (sidebarWidth - bh) / 2);
            int pillX = railLeft + sidePad;
            int pillW = Math.max(bh, railCurrentWidth - sidePad * 2);
            int radius = bh / 2;
            boolean tabHot = over && mouseY >= by && mouseY < by + bh;
            double hover = tab.motion.hover.to(tabHot ? 1 : 0, SettingsMotion.FAST,
                    SettingsMotion.Curve.STANDARD, frameNanos, motionEnabled());
            paintAlpha = modalAlpha;
            if (!tab.selected && hover > 0.01) {
                RoundedGui.smoothFill(context, pillX, by, pillW, bh, radius,
                        ink(SettingsMotion.opacity(PILL_HOVER, hover)));
                RoundedGui.smoothOutline(context, pillX, by, pillW, bh, radius,
                        ink(SettingsMotion.opacity(PILL_HOVER_OUTLINE, hover)));
            }
            if (tab.isFocused()) {
                RoundedGui.smoothOutline(context, pillX - 1, by - 1, pillW + 2, bh + 2, radius + 1, ink(0x9DC4B5FD));
            }
        }

        // Elastic Modrinth-style purple indicator morphing between tabs.
        double indTop = navTopTween.value(frameNanos);
        double indBottom = navBottomTween.value(frameNanos);
        if (indicatorAlpha > 0.01 && !navigation.isEmpty() && indTop >= 0 && indBottom > indTop) {
            PanelButton ref = activeTab != null ? activeTab : navigation.getFirst();
            int bh = ref.getHeight();
            int sidePad = Math.max(4, (sidebarWidth - bh) / 2);
            int pillX = railLeft + sidePad;
            int pillW = Math.max(bh, railCurrentWidth - sidePad * 2);
            int pillTop = (int) Math.round(indTop);
            int pillH = Math.max(bh, (int) Math.round(indBottom - indTop));
            int radius = bh / 2;
            paintAlpha = modalAlpha * indicatorAlpha;
            RoundedGui.smoothFill(context, pillX, pillTop, pillW, pillH, radius, ink(PILL_ACTIVE));
            RoundedGui.smoothOutline(context, pillX, pillTop, pillW, pillH, radius, ink(PILL_ACTIVE_OUTLINE));
            paintAlpha = modalAlpha;
        }

        // Second pass: icons and labels drawn crisply above the morphing purple pill.
        for (PanelButton tab : navigation) {
            int bx = railBaseX + (sidebarWidth - tab.getHeight()) / 2;
            int by = tab.getY(), bh = tab.getHeight();
            int sidePad = Math.max(4, (sidebarWidth - bh) / 2);
            int pillX = railLeft + sidePad;
            int pillW = Math.max(bh, railCurrentWidth - sidePad * 2);
            int radius = bh / 2;
            double hover = tab.motion.hover.value(frameNanos);
            double overlap = 0;
            if (indicatorAlpha > 0.01 && indTop >= 0 && indBottom > indTop) {
                double covered = Math.max(0, Math.min(by + bh, indBottom) - Math.max(by, indTop));
                overlap = Math.clamp(covered / Math.max(1.0, bh), 0, 1) * indicatorAlpha;
            }
            int baseColor = SettingsMotion.mix(MUTED, INK, hover);
            int iconColor = SettingsMotion.mix(baseColor, PILL_ACTIVE_INK, overlap);
            paintAlpha = modalAlpha;
            int iconSize = Math.min(14, Math.max(10, bh - 12));
            SettingsTypography.icon(context, tab.navigationCategory.name(),
                    bx + (bh - iconSize) / 2, by + (bh - iconSize) / 2, iconSize, ink(iconColor));
            if (labelAlpha > 0.01 && pillW > bh + 4) {
                int clipLeft = right ? pillX + Math.max(8, radius / 2) : bx + bh;
                int clipRight = right ? bx - 2 : pillX + pillW - Math.max(6, radius / 2);
                if (clipRight > clipLeft) {
                    GuiTransform.enableScissor(context, clipLeft, by, clipRight, by + bh);
                    try {
                        paintAlpha = modalAlpha * labelAlpha;
                        int labelX = right ? clipLeft + textSlide : clipLeft + 4 - textSlide;
                        drawUi(context, tab.getMessage(), labelX, textY(by + bh / 2.0, .92),
                                iconColor, .92, tab.selected || overlap > 0.5);
                    } finally {
                        context.disableScissor();
                        paintAlpha = modalAlpha;
                    }
                }
            }
        }

        drawRailUtilityButton(context, discordButton, "discord", over, railLeft, railBaseX, labelAlpha, textSlide, right, false);
        drawRailUtilityButton(context, swapSideButton, "swap", over, railLeft, railBaseX, labelAlpha, textSlide, right, false);

        if (profileButton != null) {
            int py = profileButton.getY(), ph = profileButton.getHeight();
            context.fill(railLeft + 8, py - 6, railRight - 8, py - 5, ink(0x18FFFFFF));
            int pSide = 6;
            int pillX = railLeft + pSide;
            int pillW = Math.max(ph, railCurrentWidth - pSide * 2);
            boolean profHot = over && mouseY >= py && mouseY < py + ph;
            double profHover = profileButton.motion.hover.to(profHot ? 1 : 0, SettingsMotion.FAST,
                    SettingsMotion.Curve.STANDARD, frameNanos, motionEnabled());
            if (profHover > 0.01) {
                RoundedGui.smoothFill(context, pillX, py, pillW, ph, ph / 2,
                        ink(SettingsMotion.opacity(PILL_HOVER, profHover)));
                RoundedGui.smoothOutline(context, pillX, py, pillW, ph, ph / 2,
                        ink(SettingsMotion.opacity(PILL_HOVER_OUTLINE, profHover)));
            }
            int avatarSize = Math.min(24, Math.max(16, ph - 6));
            int avatarX = railBaseX + (sidebarWidth - avatarSize) / 2;
            int avatarY = py + (ph - avatarSize) / 2;
            if (!profileAvatar.draw(context, avatarX, avatarY, avatarSize, avatarSize, avatarSize / 2, modalAlpha)) {
                RoundedGui.smoothFill(context, avatarX, avatarY, avatarSize, avatarSize, avatarSize / 2, ink(0xFF282832));
                String initial = primary.isEmpty() ? "?" : primary.substring(0, 1).toUpperCase(Locale.ROOT);
                int iw = (int) Math.round(font.width(bold(Component.literal(initial))) * .9);
                drawUi(context, Component.literal(initial), avatarX + (avatarSize - iw) / 2,
                        textY(avatarY + avatarSize / 2.0, .9), INK, .9, true);
            }
            if (labelAlpha > 0.01 && railCurrentWidth > sidebarWidth + 6) {
                int clipLeft = right ? railLeft + 8 : railBaseX + sidebarWidth;
                int clipRight = right ? railBaseX - 2 : railRight - 8;
                if (clipRight > clipLeft) {
                    GuiTransform.enableScissor(context, clipLeft, py, clipRight, py + ph);
                    try {
                        paintAlpha = modalAlpha * labelAlpha;

                        if (!handle.isEmpty()) {
                            drawFooterLabel(context, Component.literal(primary), clipLeft, clipRight, py + ph * .34, .88, INK, true, textSlide, right);
                            drawFooterLabel(context, Component.literal(handle), clipLeft, clipRight, py + ph * .72, .72, TERTIARY, false, textSlide, right);
                        } else {
                            drawFooterLabel(context, Component.literal(primary), clipLeft, clipRight, py + ph / 2.0, .86, INK, true, textSlide, right);
                        }
                    } finally {
                        context.disableScissor();
                        paintAlpha = modalAlpha;
                    }
                }
            }
        }

        if (brandButton != null) {
            int by = brandButton.getY(), bh = brandButton.getHeight();
            int bSide = Math.max(6, (sidebarWidth - bh) / 2);
            int pillX = railLeft + bSide;
            int pillW = Math.max(bh, railCurrentWidth - bSide * 2);
            boolean brandHot = over && mouseY >= by && mouseY < by + bh;
            double brandHover = brandButton.motion.hover.to(brandHot ? 1 : 0, SettingsMotion.FAST,
                    SettingsMotion.Curve.STANDARD, frameNanos, motionEnabled());
            if (brandHover > 0.01) {
                RoundedGui.smoothFill(context, pillX, by, pillW, bh, bh / 2,
                        ink(SettingsMotion.opacity(PILL_HOVER, brandHover)));
                RoundedGui.smoothOutline(context, pillX, by, pillW, bh, bh / 2,
                        ink(SettingsMotion.opacity(PILL_HOVER_OUTLINE, brandHover)));
            }
            int logoSize = Math.min(18, Math.max(13, bh - 6));
            int logoX = railBaseX + (sidebarWidth - logoSize) / 2;
            int logoY = by + (bh - logoSize) / 2;
            PlatformTextures.drawTinted(context, NAV_LOGO, logoX, logoY, logoSize, logoSize, 0, 0, 96, 96, 96, 96, ink(INK));
            if (labelAlpha > 0.01 && railCurrentWidth > sidebarWidth + 6) {
                int clipLeft = right ? railLeft + 8 : railBaseX + sidebarWidth;
                int clipRight = right ? railBaseX - 2 : railRight - 8;
                if (clipRight > clipLeft) {
                    GuiTransform.enableScissor(context, clipLeft, by, clipRight, by + bh);
                    try {
                        paintAlpha = modalAlpha * labelAlpha;

                        drawFooterLabel(context, Component.literal(brand), clipLeft, clipRight, by + bh / 2.0, .86, INK, true, textSlide, right);
                    } finally {
                        context.disableScissor();
                        paintAlpha = modalAlpha;
                    }
                }
            }
        }
        paintAlpha = 1;
    }

    private void drawUi(GuiGraphicsExtractor context, Component value, int x, int y, int color, double scale, boolean strong) {
        if (paintAlpha <= 0) return;
        SettingsTypography.draw(context, value.getString(), x, y, font.width(strong ? bold(value) : ui(value)) * scale,
                strong, compactNavigation, scale, ink(color));
    }
    private void drawOrdered(GuiGraphicsExtractor context, net.minecraft.util.FormattedCharSequence value, int x, int y, int color, double scale) {
        if (paintAlpha <= 0) return;
        StringBuilder text = new StringBuilder(); value.accept((index, style, cp) -> { text.appendCodePoint(cp); return true; });
        SettingsTypography.draw(context, text.toString(), x, y, font.width(value) * scale, false, compactNavigation, scale, ink(color));
    }
    private void centered(GuiGraphicsExtractor context, Component value, int x, int y, int color) {
        if (paintAlpha <= 0) return;
        Component styled = ui(value); context.text(font, styled, x - font.width(styled) / 2, y, textInk(color));
    }
    private void drawBorder(GuiGraphicsExtractor context, int x, int y, int w, int h, int color) {
        context.fill(x, y, x + w, y + 1, ink(color)); context.fill(x, y + h - 1, x + w, y + h, ink(color));
        context.fill(x, y, x + 1, y + h, ink(color)); context.fill(x + w - 1, y, x + w, y + h, ink(color));
    }

    @Override protected boolean handleMouseScrolled(double x, double y, double horizontal, double vertical) {
        if (colorEntry != null) return true;
        if (peeking || closing || vertical == 0) return false;
        if (openChoiceEntry != null) {
            if (x >= choiceBoxX && x < choiceBoxX + choiceBoxW && y >= choiceBoxY && y < choiceBoxY + choiceBoxH && choiceMaxScroll > 0) {
                choiceScroll = Math.clamp(choiceScroll + (vertical > 0 ? -CHOICE_ITEM_H : CHOICE_ITEM_H), 0, choiceMaxScroll);
                return true;
            }
            closeChoice();
        }
        revealChoice = "";
        if (controlDown() && !editing) {
            preferences.setSettingsUiScale(preferences.getSettingsUiScale() * Math.pow(1.08, Math.clamp(vertical, -4, 4)));
            savePreferences(); setFocused(null); selectingSearch = false; selectionField = null;
            applyUiScale(); return true;
        }
        if (isStudioTabActive() && x >= studioBoxX && x < studioBoxX + studioBoxW
                && y >= studioBoxY && y < studioBoxY + studioBoxH) {
            int visibleLines = Math.max(1, (studioBoxH - 8) / STUDIO_LINE_HEIGHT);
            studioBuffer.scrollBy(vertical > 0 ? -1 : 1, visibleLines);
            return true;
        }
        if (editing || x < rowLeft || x > rowLeft + rowWidth + 10 || y < listTop || y > listBottom) return false;
        scrollTarget = Math.clamp(scrollTarget + (vertical > 0 ? -52 : 52), 0, maxScroll());
        if (!motionEnabled() || probeTime != Long.MIN_VALUE) snapScroll((int) Math.round(scrollTarget));
        setFocused(null); positionRows(); return true;
    }
    @Override protected boolean handleKeyPressed(int key, int scanCode, int modifiers) {
        if (isStudioTabActive() && studioEditorFocused) {
            if (handleStudioEditorKey(key, modifiers)) return true;
        }
        if (modifiers == 0 && !(getFocused() instanceof SearchField)
                && !studioEditorFocused
                && dev.relaylyrics.client.SettingsKeyBinding.matches(key)) {
            onClose();
            return true;
        }
        if (category == Category.JI_AFK && key == InputConstants.KEY_SPACE && MusicRhythm.calibrating()) {
            String result = MusicRhythm.tapCalibration(System.nanoTime());
            if (!result.isEmpty()) calibrationStatus = result;
            return true;
        }
        if (bridgePrompt) {
            if (key == InputConstants.KEY_ESCAPE) { dismissBridgePrompt(); return true; }
            return false;
        }
        if (colorEntry != null) {
            if (key == InputConstants.KEY_ESCAPE) { closeColorEditor(false); return true; }
            if (sungDraft != null && sungDraft.gradient() && getFocused() != colorHex) {
                if (key == InputConstants.KEY_DELETE && sungDraft.canRemove()) {
                    removeGradientStop();
                    return true;
                }
                if (key == InputConstants.KEY_LEFT || key == InputConstants.KEY_RIGHT) {
                    sungDraft.selectAdjacent(key == InputConstants.KEY_LEFT ? -1 : 1);
                    selectGradientColor();
                    return true;
                }
            }
            if ((key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) && getFocused() == colorHex) {
                closeColorEditor(true); return true;
            }
            return false;
        }
        if (getFocused() instanceof RangeSlider range && range.active && range.visible && range.key(key)) return true;
        if (controlDown() && key == InputConstants.KEY_0 && !editing) {
            preferences.setSettingsUiScale(1); savePreferences(); applyUiScale(); return true;
        }
        if (!editing && !confirmRestore && key == InputConstants.KEY_F && dev.relaylyrics.client.PlatformInput.shortcut(modifiers) && searchField != null) {
            setFocused(searchField); searchField.setFocused(true); return true;
        }
        if (key == InputConstants.KEY_ESCAPE && openChoiceEntry != null) {
            closeChoice(); return true;
        }
        if (key == InputConstants.KEY_ESCAPE && !searchQuery.isBlank() && expandedChoice.isEmpty() && !confirmRestore && !editing) {
            searchQuery = ""; snapScroll(0); rebuild(); return true;
        }
        if (key == InputConstants.KEY_ESCAPE && (!expandedChoice.isEmpty() || confirmRestore || editing)) {
            closeChoice(); confirmRestore = false; editing = false; rebuild(); return true;
        }
        if (editing && (key == InputConstants.KEY_RIGHT || key == InputConstants.KEY_LEFT
                || key == InputConstants.KEY_DOWN || key == InputConstants.KEY_UP)) {
            int dx = key == InputConstants.KEY_RIGHT ? 1 : key == InputConstants.KEY_LEFT ? -1 : 0;
            int dy = key == InputConstants.KEY_DOWN ? 1 : key == InputConstants.KEY_UP ? -1 : 0;
            if (dev.relaylyrics.client.PlatformInput.shift(modifiers)) {
                var overlay = RelayLyricsClient.overlay();
                if (overlay != null && overlay.isSquareVideo()) editHeight += dx + dy;
                else { editWidth += dx; editHeight += dy; }
            }
            else { editX += dx; editY += dy; }
            persistEdit(); return true;
        }
        if (getFocused() instanceof SearchField && key != InputConstants.KEY_ESCAPE) return false;
        if (!editing && (key == InputConstants.KEY_PAGEUP || key == InputConstants.KEY_PAGEDOWN)) {
            scrollTarget = Math.clamp(scrollTarget + (key == InputConstants.KEY_PAGEUP ? -140 : 140), 0, maxScroll());
            if (!motionEnabled() || probeTime != Long.MIN_VALUE) snapScroll((int) Math.round(scrollTarget));
            setFocused(null); positionRows(); return true;
        }
        return false;
    }
    @Override protected boolean handleMouseClicked(double x, double y, int button) {
        if (closing || swappingSide) return true;
        if (openChoiceEntry != null && !choiceClosing && button == InputConstants.MOUSE_BUTTON_LEFT) {
            if (x >= choiceBoxX && x < choiceBoxX + choiceBoxW && y >= choiceBoxY && y < choiceBoxY + choiceBoxH) {
                int listTopY = choiceBoxY + CHOICE_PAD;
                int idx = (int) Math.floor((y - listTopY + choiceScroll) / CHOICE_ITEM_H);
                if (idx >= 0 && idx < openChoiceEntry.options.size()) {
                    Entry picked = openChoiceEntry;
                    picked.select.accept(idx);
                    changed(picked, true);
                    closeChoice();
                    rebuildRows(false, false);
                }
                return true;
            }
            closeChoice();
            return true;
        }
        int hitWidth = Math.max(sidebarWidth, railCurrentWidth);
        int railHitLeft = menuRight() ? width - hitWidth : 0;
        int railHitRight = menuRight() ? width : hitWidth;
        if (button == InputConstants.MOUSE_BUTTON_LEFT && !peeking && !editing && !bridgePrompt && colorEntry == null && !confirmRestore
                && x >= railHitLeft && x < railHitRight
                && y >= modalY && y < modalY + modalHeight) {
            for (PanelButton tab : navigation) {
                if (y >= tab.getY() && y < tab.getY() + tab.getHeight()) {
                    changeCategory(tab.navigationCategory);
                    return true;
                }
            }
            if (discordButton != null && y >= discordButton.getY() && y < discordButton.getY() + discordButton.getHeight()) {
                openDiscord();
                return true;
            }
            if (swapSideButton != null && y >= swapSideButton.getY() && y < swapSideButton.getY() + swapSideButton.getHeight()) {
                toggleMenuSide();
                return true;
            }
            if (profileButton != null && y >= profileButton.getY() && y < profileButton.getY() + profileButton.getHeight()) {
                openProfileOnSite();
                return true;
            }
            if (brandButton != null && y >= brandButton.getY() && y < brandButton.getY() + brandButton.getHeight()) {
                openWebsite();
                return true;
            }
            return true;
        }
        if (!editing && !bridgePrompt && colorEntry == null && !confirmRestore && category == null && searchQuery.isBlank() && panelSlide <= 0.05) {
            if (button == InputConstants.MOUSE_BUTTON_LEFT && (x < railHitLeft || x >= railHitRight)) onClose();
            return true;
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT && colorEntry == null && !editing && overScrollbar(x, y)) {
            int thumbY = scrollbarThumbY(), thumb = scrollbarThumb();
            // On the thumb keep the grab point; on the track centre the thumb under the cursor.
            scrollbarGrab = y >= thumbY && y <= thumbY + thumb ? y - thumbY : thumb / 2.0;
            scrollbarDragging = true;
            setFocused(null);
            dragScrollbarTo(y);
            return true;
        }
        if (colorEntry != null && button == InputConstants.MOUSE_BUTTON_LEFT) {
            if (x < modalX || x >= modalX + modalWidth || y < modalY || y >= modalY + modalHeight) {
                closeColorEditor(false);
                return true;
            }
            if (sungDraft != null && sungDraft.gradient()
                    && x >= gradientX - 5 && x <= gradientX + gradientWidth + 5
                    && y >= gradientY - 2 && y < gradientY + 21) {
                int position = gradientPosition(x);
                int tolerance = Math.round(5f * SungTextColor.RANGE / (gradientWidth - 1));
                if (sungDraft.pick(position, tolerance)) {
                    stopDragOffset = sungDraft.position() - position;
                    colorDrag = ColorDrag.STOP;
                    setFocused(null);
                    selectGradientColor();
                }
                return true;
            }
            if (colorHex != null && x >= colorX - 2 && x < colorX + colorWidth + 2) {
                if (y >= colorY && y < colorY + toneHeight) colorDrag = ColorDrag.TONE;
                else if (y >= hueY - 2 && y < hueY + 12) colorDrag = ColorDrag.HUE;
                if (colorDrag != ColorDrag.NONE) {
                    setFocused(null);
                    updateColorDrag(x, y);
                    return true;
                }
            }
        }
        for (Row row : rows) for (var control : row.widgets) {
            if (control.visible && control.isMouseOver(x,y) && (row.leaving || y < rowTop(row)+row.inset || y >= rowBottom(row))) return true;
        }
        if (!editing && button == InputConstants.MOUSE_BUTTON_LEFT) for (Row row : rows) {
            if (!row.leaving && !row.widgets.isEmpty() && row.widgets.getFirst() instanceof RangeSlider range
                    && range.active && range.visible && range.isMouseOver(x, y)) {
                setFocused(range);
                draggedRange = range;
                range.press(x, y);
                return true;
            }
        }
        if (!editing && button == InputConstants.MOUSE_BUTTON_LEFT) for (Row row : rows) {
            if (row.entry.kind == Kind.GROUP && !row.leaving && x >= rowLeft && x < rowLeft+rowWidth
                    && y >= Math.max(listTop,contentTop(row)) && y < Math.min(listBottom,rowBottom(row))
                    && row.widgets.get(0) instanceof PanelButton control) { setFocused(control); control.setFocused(true); control.invoke.run(); return true; }
        }
        if (!editing && button == InputConstants.MOUSE_BUTTON_LEFT) {
            pointerHeld = true;
            pressedKey = "";
            for (var child : children()) if (child instanceof PanelButton control && control.active && control.visible && control.isMouseOver(x, y)) {
                pressedKey = control.key; break;
            }
        }
        if (!editing && button == InputConstants.MOUSE_BUTTON_LEFT && isStudioTabActive() && studioCurveMode) {
            if (curveGraphW > 0 && x >= curveGraphX - 4 && x <= curveGraphX + curveGraphW + 4
                    && y >= curveGraphY - 4 && y <= curveGraphY + curveGraphH + 4) {
                double p1x = curveGraphX + bezierX1 * curveGraphW;
                double p1y = curveGraphY + (1.0 - bezierY1) * curveGraphH;
                double p2x = curveGraphX + bezierX2 * curveGraphW;
                double p2y = curveGraphY + (1.0 - bezierY2) * curveGraphH;
                double d1 = (x - p1x) * (x - p1x) + (y - p1y) * (y - p1y);
                double d2 = (x - p2x) * (x - p2x) + (y - p2y) * (y - p2y);
                activeCurveHandle = d1 <= d2 ? 1 : 2;
                updateCurveOrTimelineDrag(x, y);
                return true;
            }
            if (timelineBarW > 0 && x >= timelineBarX && x <= timelineBarX + timelineBarW
                    && y >= timelineBarY - 4 && y <= timelineBarY + timelineBarH + 4) {
                activeCurveHandle = 3;
                previewPlaying = false;
                updateCurveOrTimelineDrag(x, y);
                return true;
            }
        }
        if (!editing && button == InputConstants.MOUSE_BUTTON_LEFT && isStudioTabActive() && !studioCurveMode
                && x >= studioBoxX && x < studioBoxX + studioBoxW
                && y >= studioBoxY && y < studioBoxY + studioBoxH) {
            studioEditorFocused = true;
            setFocused(null);
            selectingSearch = false;
            selectionField = null;
            if (studioMenuRows > 0 && x >= studioMenuX && x < studioMenuX + studioMenuW
                    && y >= studioMenuY && y < studioMenuY + studioMenuRows * STUDIO_SUGGESTION_HEIGHT) {
                int index = studioMenuFirst + (int) (y - studioMenuY) / STUDIO_SUGGESTION_HEIGHT;
                if (index < studioSuggestions.size()) acceptStudioSuggestion(studioSuggestions.get(index));
                return true;
            }
            int clickedLine = studioBuffer.scrollLine() + Math.max(0, (int) (y - studioBoxY - 4) / STUDIO_LINE_HEIGHT);
            var lines = studioBuffer.lines();
            int row = Math.clamp(clickedLine, 0, lines.size() - 1);
            String line = lines.get(row);
            var spans = studioHighlights(lines).get(row);
            double relativeX = x - studioBoxX - STUDIO_GUTTER + studioScrollX;
            int left = 0, right = line.length();
            while (left < right) {
                int column = (left + right) / 2;
                double midpoint = (studioCodeXAt(line, spans, column) + studioCodeXAt(line, spans, column + 1)) * .5;
                if (relativeX >= midpoint) left = column + 1;
                else right = column;
            }
            studioBuffer.setCursorLineColumn(row + 1, left + 1);
            dismissStudioSuggestions();
            return true;
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT) {
            studioEditorFocused = false;
        }
        if (!editing && button == InputConstants.MOUSE_BUTTON_LEFT) for (var child : children()) {
            if (child instanceof SearchField field && field.visible && field.isMouseOver(x, y)) {
                setFocused(field); field.setFocused(true); selectingSearch = true; selectionField = field;
                field.moveCursorTo(field.cursorAt(x), false); return true;
            }
        }
        if (!editing && button == InputConstants.MOUSE_BUTTON_LEFT && peekButton != null && peekButton.isMouseOver(x, y)) {
            peeking = true; return true;
        }
        if (!editing && !confirmRestore && button == InputConstants.MOUSE_BUTTON_LEFT && (x < modalX || x >= modalX + modalWidth || y < modalY || y >= modalY + modalHeight)) {
            onClose(); return true;
        }
        if (!editing || button != InputConstants.MOUSE_BUTTON_LEFT || x < editX || y < editY || x > editX + editSurfaceWidth() || y > editY + editHeight) return false;
        int resizeEdges = dev.relaylyrics.client.music.PopupResizeGesture.edgesAt(x, y, editX, editY, editSurfaceWidth(), editHeight, 6);
        resizeSizeProfile = popupSizeProfile();
        editRawX = editX; editRawY = editY;
        editorGuides = null; editorAlignment.clear();
        resizing = resizeEdges != 0;
        if (resizing) editorResizeStart = new dev.relaylyrics.client.music.PopupResizeGesture.Start(editX, editY, editSurfaceWidth(), editHeight, x, y, resizeEdges);
        if (resizing) { var overlay = RelayLyricsClient.overlay(); resizeSquareVideo = overlay != null && overlay.isSquareVideo(); resizeVideoAspect = overlay == null ? 0 : overlay.popupVideoAspect(); }
        dragging = !resizing; dragX = (int) x; dragY = (int) y; return true;
    }
    @Override protected boolean handleMouseDragged(double x, double y, int button, double dx, double dy) {
        if (activeCurveHandle != 0 && button == InputConstants.MOUSE_BUTTON_LEFT) { updateCurveOrTimelineDrag(x, y); return true; }
        if (scrollbarDragging && button == InputConstants.MOUSE_BUTTON_LEFT) { dragScrollbarTo(y); return true; }
        if (draggedRange != null && button == InputConstants.MOUSE_BUTTON_LEFT) {
            draggedRange.moveTo(x);
            return true;
        }
        if (colorDrag != ColorDrag.NONE && button == InputConstants.MOUSE_BUTTON_LEFT) {
            updateColorDrag(x, y);
            return true;
        }
        if (selectingSearch && selectionField != null && button == InputConstants.MOUSE_BUTTON_LEFT) { selectionField.moveCursorTo(selectionField.cursorAt(x), true); return true; }
        if (!editing || (!resizing && !dragging)) return false;
        int mx = (int) x, my = (int) y;
        if (resizing) {
            int top = height < 240 ? 30 : 52;
            var frame = editorResizeStart.resize(x, y, 12, top, width - 12, height - 44);
            editX = frame.x(); editY = frame.y(); editWidth = frame.width(); editHeight = frame.height();
        }
        else {
            editRawX += mx - dragX; editRawY += my - dragY;
            editX = editRawX; editY = editRawY;
            if (GuiTransform.shiftDown()) {
                editorGuides = editorAlignment.align(new dev.relaylyrics.client.music.PopupAlignment.Rect(editX, editY, editSurfaceWidth(), editHeight),
                        width, height, editorAlignmentTargets(), 8 / uiScale);
                editX = editorGuides.bounds().x(); editY = editorGuides.bounds().y();
            } else { editorGuides = null; editorAlignment.clear(); }
        }
        dragX = mx; dragY = my; persistEdit(); return true;
    }
    private java.util.List<dev.relaylyrics.client.music.PopupAlignment.Target> editorAlignmentTargets() {
        return dev.relaylyrics.client.InventoryLyricsController.popupAlignmentTargets().stream().map(target -> {
            var r = target.bounds();
            return new dev.relaylyrics.client.music.PopupAlignment.Target(target.id(), target.label(),
                    new dev.relaylyrics.client.music.PopupAlignment.Rect((int) Math.round(r.x() / uiScale), (int) Math.round(r.y() / uiScale),
                            (int) Math.round(r.width() / uiScale), (int) Math.round(r.height() / uiScale)));
        }).toList();
    }
    private int editSurfaceWidth() {
        var overlay = RelayLyricsClient.overlay();
        if (resizing) return editWidth;
        return overlay == null ? editWidth : overlay.expandedPopupWidth(editWidth, editHeight);
    }
    private void persistEdit() {
        var overlay = RelayLyricsClient.overlay();
        if (resizing ? resizeSquareVideo : overlay != null && overlay.isSquareVideo()) editHeight = Math.min(editHeight, width - 24);
        int extra = Math.max(0, editSurfaceWidth() - editWidth);
        editWidth = Math.clamp(editWidth, 96, Math.min(900, Math.max(96, width - extra - 24)));
        int top = height < 240 ? 30 : 52;
        editHeight = Math.clamp(editHeight, 64, Math.min(600, Math.max(100, height - top - 44)));
        editX = Math.clamp(editX, 12, Math.max(12, width - editSurfaceWidth() - 12));
        editY = Math.clamp(editY, top, Math.max(top, height - editHeight - 44));
        preferences.setLyricsX(editX); preferences.setLyricsY(editY);
        preferences.setPopupWidth(popupSizeProfile(), editWidth);
        preferences.setPopupHeight(popupSizeProfile(), editHeight); saveDelay = 10;
    }
    @Override protected boolean handleMouseReleased(double x, double y, int button) {
        if (activeCurveHandle != 0 && button == InputConstants.MOUSE_BUTTON_LEFT) { activeCurveHandle = 0; return true; }
        if (scrollbarDragging && button == InputConstants.MOUSE_BUTTON_LEFT) { scrollbarDragging = false; return true; }
        if (draggedRange != null && button == InputConstants.MOUSE_BUTTON_LEFT) {
            draggedRange = null;
            if (saveDelay > 0) { savePreferences(); saveDelay = 0; }
            return true;
        }
        if (colorDrag != ColorDrag.NONE && button == InputConstants.MOUSE_BUTTON_LEFT) {
            colorDrag = ColorDrag.NONE;
            return true;
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT) { pointerHeld = false; pressedKey = ""; }
        boolean handled = dragging || resizing || peeking || selectingSearch; selectingSearch = false; peeking = false; dragging = false; resizing = false;
        if (saveDelay > 0) { savePreferences(); saveDelay = 0; } return handled;
    }
    /** Inventory input adapter compatibility; values have explicit minus buttons now. */
    public boolean handleSecondaryClick(double x, double y, int button) { return false; }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() {
        MusicRhythm.cancelCalibration();
        savePreferences();
        if (closing || !motionEnabled() || editing || peeking || bridgePrompt || colorEntry != null
                || confirmRestore || probeTime != Long.MIN_VALUE) {
            finishClose();
            return;
        }
        closing = true;
        setFocused(null);
    }
    private void finishClose() {
        closing = false;
        Minecraft.getInstance().gui.setScreen(parent);
    }
    @Override public void removed() {
        if (preferences == RelayLyricsClient.preferences() && probeTime == Long.MIN_VALUE) {
            lastCategory = category;
            lastScroll = scroll;
            lastClosedNanos = System.nanoTime();
        }
        profileAvatar.close();
        clearCommunityAvatars();
        savePreferences();
        if (preferences != RelayLyricsClient.preferences() && RelayLyricsClient.overlay() != null)
            RelayLyricsClient.overlay().releaseCurrentSongPreview();
        super.removed();
    }

    public static void verifyWorldTabVisibility() {
        var p = RelayLyricsClient.preferences(); boolean original = p.isWorldLyrics();
        try {
            LyricsConfigScreen screen = new LyricsConfigScreen(null);
            p.setWorldLyrics(false);
            if (!screen.catalog.categories().contains(Category.WORLD)) throw new IllegalStateException("World category must remain discoverable");
            Entry toggle = screen.catalog.entries(Category.WORLD).stream().filter(e -> e.key.endsWith(".world_lyrics")).findFirst().orElseThrow();
            toggle.activate.run();
            if (screen.catalog.entries(Category.WORLD).size() != 9) throw new IllegalStateException("World page must have nine primary controls");
            toggle.activate.run();
            if (screen.catalog.entries(Category.WORLD).size() != 1) throw new IllegalStateException("Disabled world controls remain visible");
        } finally { p.setWorldLyrics(original); }
    }
    void verifyScrollbarInteraction() {
        category = renderedCategory = Category.POPUP;
        panelSlideMotion.snap(1);
        for (String section : List.of("typography", "interaction", "effects", "background"))
            catalog.expand(section);
        rebuild();
        snapScroll(0); positionRows();
        if (maxScroll() == 0) throw new IllegalStateException("Scrollbar fixture requires overflow");
        int x = rowLeft + rowWidth + 7;
        int y = scrollbarThumbY() + scrollbarThumb() / 2;
        int left = InputConstants.MOUSE_BUTTON_LEFT;
        if (!handleMouseClicked(x, y, left) || !handleMouseDragged(x, listBottom + 25, left, 0, 25)
                || scroll != maxScroll() || !handleMouseReleased(x, listBottom + 25, left))
            throw new IllegalStateException("Scrollbar thumb drag did not reach the bottom");
        if (!handleMouseClicked(x, listTop + 1, left) || scroll != 0 || !handleMouseReleased(x, listTop + 1, left))
            throw new IllegalStateException("Scrollbar track click did not return to the top");
    }

    /** Called only by the opt-in screenshot fixture, using disposable preferences. */
    void configureProbe(String stage) {
        if (Boolean.getBoolean("lyrica.configAccordionSelfTest")) {
            preferences.setLyricsAnimations(true); probeTime = 1_000_000_000L;
            modalMotion.snap(1); paneMotion.snap(1); panelSlideMotion.snap(1);
            category = renderedCategory = Category.POPUP;
            rebuild();
            if (stage.equals("cards_style")) return;
            var sidebar = navigation.get(0); var search = searchField;
            Row header = rows.stream().filter(row -> row.entry.key.endsWith(".group.effects")).findFirst().orElseThrow();
            PanelButton toggle = (PanelButton) header.widgets.get(0);
            if (stage.equals("reduced")) preferences.setLyricsAnimations(false);
            if (stage.equals("category_60")) {
                changeCategory(Category.ISLAND); probeTime += 60_000_000L;
            } else {
                toggle.invoke.run();
                if (stage.startsWith("collapse_") || stage.equals("reverse_40")) {
                    probeTime += 300_000_000L; updateRowMotion(); toggle.invoke.run();
                    probeTime += 60_000_000L; updateRowMotion();
                    if (stage.equals("reverse_40")) { toggle.invoke.run(); probeTime += 40_000_000L; }
                } else if (stage.startsWith("accordion_")) probeTime += Long.parseLong(stage.substring(10))*1_000_000L;
                else probeTime += 270_000_000L;
            }
            updateRowMotion();
            if (navigation.get(0) != sidebar || searchField != search) throw new IllegalStateException("Expansion rebuilt the settings chrome");
            if (!stage.equals("category_60") && rowViews.get(header.id).widgets.get(0) != toggle) throw new IllegalStateException("Disclosure trigger was recreated");
            if (paneMotion.value(probeTime) != 1) throw new IllegalStateException("Accordion faded the whole pane");
            if (stage.equals("accordion_80") && rows.stream().noneMatch(row -> row.opacity>0 && row.opacity<1)) throw new IllegalStateException("Missing intermediate item fade");
            if (stage.equals("collapse_60") && rows.stream().noneMatch(row -> row.leaving)) throw new IllegalStateException("Collapse removed content before its exit");
            if (stage.equals("reduced") && rows.stream().anyMatch(row -> row.opacity != 1)) throw new IllegalStateException("Reduced motion did not settle");
            return;
        }
        if (Boolean.getBoolean("lyrica.configConnectionSelfTest")) {
            preferences.setSettingsUiScale(1); applyUiScale();
            if (stage.equals("spicy_key")) {
                category = Category.SOURCES; catalog.expand("spicy_account"); rebuild();
                SearchField field = rows.stream().filter(row -> row.entry.kind == Kind.TEXT).flatMap(row -> row.widgets.stream()).filter(widget -> widget instanceof SearchField).map(widget -> (SearchField) widget).findFirst().orElseThrow();
                field.setValue("sl_pk_fixture_client_123");
                if (field.displayInput().contains("fixture") || !"sl_pk_fixture_client_123".equals(spicyKeyDraft)) throw new IllegalStateException("Key field masking or draft update failed");
                rebuild();
                if (!"sl_pk_fixture_client_123".equals(spicyKeyDraft)) throw new IllegalStateException("Rebuilding lost the key draft");
                return;
            }
            category = Category.CONNECTION;
            String group = "spotify_account";
            if (stage.equals("spotify_setup")) catalog.expand("spotify_setup");
            openConnectionGroup(group);
            if (stage.equals("spotify_setup")) {
                for (Row row : rows) if (row.entry.key.endsWith(".group.spotify_setup")) { scroll = Math.clamp(row.offset,0,maxScroll()); positionRows(); break; }
            }
            if (stage.equals("zoom_small") || stage.equals("zoom_large")) {
                double old = uiScale;
                probeControl = true;
                try {
                    handleMouseScrolled(rowLeft + 2,listTop + 2,0,stage.equals("zoom_small") ? -4 : 4);
                } finally { probeControl = false; }
                if (stage.equals("zoom_small") ? uiScale >= old : uiScale <= old) throw new IllegalStateException("Control-wheel did not zoom settings");
            }
            return;
        }
        if (stage.equals("opening_35") || stage.equals("opening_reduced")) {
            preferences.setLyricsAnimations(stage.equals("opening_35"));
            probeTime = 1_000_000_000L;
            modalMotion.to(1, SettingsMotion.MODAL, SettingsMotion.Curve.OUT, probeTime, motionEnabled());
            probeTime += 35_000_000L;
        }
        probeSearch = stage.equals("search");
        searchQuery = probeSearch ? "Canvas" : "";
        panelSlideMotion.snap(1);
        category = renderedCategory = switch (stage) {
            case "appearance", "choices", "motion_artwork", "quality_choices", "custom", "effects", "languages", "translation_provider" -> Category.POPUP;
            case "connection" -> Category.CONNECTION;
            case "sources", "sources_end", "source_priority", "priority_choices", "compact_priority" -> Category.SOURCES;
            case "updates", "support", "advanced" -> Category.ADVANCED;
            case "experimental", "gemini_controls", "gemini_controls_lower", "gemini_controls_creative", "gemini_controls_art", "gemini_controls_actions", "world_gemini_controls" -> Category.EXPERIMENTS;
            case "world", "world_fixed" -> Category.WORLD;
            default -> Category.POPUP;
        };
        if (stage.equals("motion_artwork")) catalog.expand("motion_artwork");
        if (stage.contains("priority")) catalog.expand("source_priority");
        if (stage.equals("world_gemini_controls")) {
            preferences.setWorldLyrics(true);
            catalog.expand("world_gemini");
        }
        if (stage.startsWith("gemini_controls")) { catalog.expand("gemini_shader"); }
        if (stage.equals("effects")) catalog.expand("effects");
        if (stage.equals("languages") || stage.equals("translation_provider")) catalog.expand("languages");
        if (stage.equals("translation_provider")) { catalog.expand("translation_provider"); preferences.setTranslationProvider("Gemini"); }
        if (stage.equals("updates")) catalog.expand("updates");
        if (stage.equals("support")) catalog.expand("support");
        if (stage.equals("world") || stage.equals("world_fixed")) {
            preferences.setWorldLyrics(true); preferences.setWorldLyricsAutomatic(!stage.equals("world_fixed"));
        }
        editing = stage.equals("languages_preview") || stage.equals("languages_replace") || stage.startsWith("gemini_visual_") || stage.equals("editor") || stage.equals("compact_tiny") || java.util.Set.of("kawarp", "kawarp_later", "artist", "artist_fallback", "static", "paused").contains(stage);
        rebuild();
        if (stage.equals("translation_provider")) {
            for (Row row : rows) if (row.entry.key.endsWith("group.translation_provider")) { scroll = Math.clamp(row.offset, 0, maxScroll()); positionRows(); break; }
        }
        if (stage.equals("sources_end")) { scroll = maxScroll(); positionRows(); }
        if (stage.equals("gemini_controls_creative")) {
            for(Row row:rows)if(row.entry.key.endsWith("gemini.song_context")){scroll=Math.clamp(row.offset,0,maxScroll());positionRows();break;}
        }
        if (stage.equals("gemini_controls_art") || stage.equals("gemini_controls_actions")) {
            String target=stage.equals("gemini_controls_art")?"gemini.art_recipe":"gemini.direction";
            for(Row row:rows)if(row.entry.key.endsWith(target)){scroll=Math.clamp(row.offset,0,maxScroll());positionRows();break;}
        }
        if (stage.equals("gemini_controls_lower")) {
            for (Row row : rows) if (row.entry.key.endsWith("gemini.model")) { scroll = Math.clamp(row.offset, 0, maxScroll()); positionRows(); break; }
        }
        if (stage.equals("motion_artwork")) {
            for (Row row : rows) if (row.entry.key.endsWith(".group.motion_artwork")) {
                scroll = Math.clamp(row.offset, 0, maxScroll()); positionRows(); break;
            }
        }
        if (stage.equals("priority_choices")) openChoice(catalog.entries(category).stream().filter(e -> e.kind == Kind.CHOICE).findFirst().orElseThrow());
        if (stage.equals("quality_choices")) openChoice(catalog.entries(category).stream().filter(e -> e.key.endsWith(".background_preset")).findFirst().orElseThrow());
        if (stage.equals("choices")) openChoice(catalog.entries(category).stream().filter(e -> e.key.endsWith(".effects_preset")).findFirst().orElseThrow());
        if (stage.equals("categories") || stage.equals("compact_choices")) openChoice(catalog.entries(category).stream().filter(e -> e.kind == Kind.CHOICE).findFirst().orElseThrow());
    }
    void prepareInteractionProbe(String stage) {
        if (stage.equals("nav_hover")) {
            probeMouseX = sidebarWidth / 2;
            probeMouseY = navTop + navigation.getFirst().getHeight() / 2;
            return;
        }
        if (!stage.startsWith("ui_")) return;
        preferences.setLyricsAnimations(true);
        probeTime = 1_000_000_000L;
        modalMotion.snap(1); paneMotion.snap(1);
        if (stage.startsWith("ui_open_")) {
            modalMotion.snap(0);
            modalMotion.to(1, SettingsMotion.MODAL, SettingsMotion.Curve.OUT, probeTime, true);
            probeTime += Long.parseLong(stage.substring(8)) * 1_000_000L;
            return;
        }
        if (stage.equals("ui_peek")) { peeking = true; return; }
        if (stage.startsWith("ui_pane_")) {
            changeCategory(Category.ISLAND);
            paneMotion.to(1, SettingsMotion.PANE, SettingsMotion.Curve.OUT, probeTime, true);
            probeTime += Long.parseLong(stage.substring(8)) * 1_000_000L;
            return;
        }
        PanelButton target = rows.stream().flatMap(row -> row.widgets.stream())
                .filter(widget -> widget instanceof PanelButton button && button.kind == ButtonKind.TOGGLE)
                .map(widget -> (PanelButton) widget).findFirst().orElseThrow();
        if (target.entry.value.get().equals("@options.on")) target.entry.activate.run();
        target.motion.toggle.snap(0);
        probeMouseX = target.getX() + target.getWidth() / 2;
        probeMouseY = target.getY() + target.getHeight() / 2;
        if (stage.startsWith("ui_toggle_")) {
            target.invoke.run();
            target.motion.toggle.to(1, SettingsMotion.TOGGLE, SettingsMotion.Curve.OUT, probeTime, true);
            probeTime += Long.parseLong(stage.substring(10)) * 1_000_000L;
            double state = target.motion.toggle.value(probeTime);
            if (stage.equals("ui_toggle_40") && !(state > 0 && state < 1)) throw new IllegalStateException("Toggle skipped its intermediate frame");
            if (stage.equals("ui_toggle_220") && state != 1) throw new IllegalStateException("Toggle did not settle");
        } else if (stage.startsWith("ui_hover_")) {
            target.motion.hover.to(1, SettingsMotion.FAST, SettingsMotion.Curve.STANDARD, probeTime, true);
            probeTime += Long.parseLong(stage.substring(9)) * 1_000_000L;
        } else if (stage.equals("ui_press_60")) {
            pointerHeld = true; pressedKey = target.key;
            target.motion.press.to(.97, SettingsMotion.PRESS, SettingsMotion.Curve.OUT, probeTime, true);
            probeTime += 60_000_000L;
            if (!(target.motion.press.value(probeTime) < 1)) throw new IllegalStateException("Press did not scale");
        }
    }
    void verifyLayoutForProbe() {
        var overlay = RelayLyricsClient.overlay();
        if (!editing && overlay != null && overlay.hasCurrentSong() && previewBounds != null
                && !previewBounds.equals(overlay.popupBoundsSnapshot(viewportWidth, viewportHeight)))
            throw new IllegalStateException("Settings changed the live popup bounds");
        if (probeSearch) {
            String savedQuery = searchQuery;
            boolean focusedBefore = searchField != null && searchField.isFocused();
            if (!handleKeyPressed(InputConstants.KEY_F, 0, dev.relaylyrics.client.PlatformInput.CONTROL) || searchField == null || !searchField.isFocused())
                throw new IllegalStateException("Ctrl+F did not focus settings search");
            if (!handleKeyPressed(InputConstants.KEY_ESCAPE, 0, 0) || !searchQuery.isEmpty())
                throw new IllegalStateException("Escape did not clear settings search");
            searchQuery = savedQuery; rebuild();
            if (!focusedBefore) setFocused(null);
        }
        if (!editing && (modalX < 0 || modalY < 0 || modalX + modalWidth > width || modalY + modalHeight > height))
            throw new IllegalStateException("Modal outside viewport");
        if (!searchQuery.isBlank() && rows.isEmpty()) throw new IllegalStateException("Global settings search found no rows");
        for (Row row : rows) for (var widget : row.widgets) {
            if (!widget.visible) continue;
            if (widget.getX() < 0 || widget.getY() < listTop || widget.getX() + widget.getWidth() > width
                    || widget.getY() + widget.getHeight() > listBottom) throw new IllegalStateException("Setting outside viewport: " + row.entry.key);
            if (!hasTranslation(row.entry.key)) throw new IllegalStateException("Untranslated setting: " + row.entry.key);
        }
        if (maxScroll() > 0 && !editing) {
            int original = scroll;
            mouseScrolled((rowLeft + rowWidth / 2.0) * uiScale, (listTop + 10) * uiScale, 0, original == maxScroll() ? 1 : -1);
            if (scroll == original) throw new IllegalStateException("Scaled pointer missed settings scroll area");
            scroll = original; positionRows();
            handleKeyPressed(InputConstants.KEY_PAGEDOWN, 0, 0);
            if (scroll <= original && original < maxScroll()) throw new IllegalStateException("Page Down did not scroll settings");
            scroll = original; positionRows();
        }
        if (editing) {
            int x = editX, w = editWidth;
            handleKeyPressed(InputConstants.KEY_RIGHT, 0, 0);
            if (editX == x && editX + editWidth + 12 < width) throw new IllegalStateException("Keyboard move failed");
            handleKeyPressed(InputConstants.KEY_RIGHT, 0, dev.relaylyrics.client.PlatformInput.SHIFT);
            if (editWidth == w && editWidth < Math.min(900, width - 24)) throw new IllegalStateException("Keyboard resize failed");
        }
    }
    private static final class Row {
        final Entry entry; int offset; final int baseHeight, height, labelWidth; final String detail; final boolean below;
        String id = "", caption = ""; int inset;
        boolean sectionStart, leaving;
        double visualOffset, visualHeight, opacity = 1;
        final java.util.Map<AbstractWidget, Boolean> enabled = new java.util.IdentityHashMap<>();
        final List<AbstractWidget> widgets = new ArrayList<>();
        final List<Integer> widgetOffsets = new ArrayList<>();
        Row(Entry entry, int offset, int baseHeight, int extensionHeight, int labelWidth, String detail, boolean below) {
            this.entry = entry; this.offset = offset; this.baseHeight = baseHeight; this.height = baseHeight + extensionHeight;
            this.labelWidth = labelWidth; this.detail = detail; this.below = below;
        }
        void add(AbstractWidget widget, int offset) { widgets.add(widget); widgetOffsets.add(offset); }
    }
    private enum ButtonKind { ACTION, NAV, CLOSE, PEEK, DISCORD, SWAP, PROFILE, BRAND, TOGGLE, GROUP, OPTION, INFO, SWATCH, COMMUNITY }
    private final class PanelButton extends Button {
        private final ButtonKind kind;
        private final Entry entry;
        private Category navigationCategory;
        private final String key;
        private final ButtonMotion motion;
        private final Runnable invoke;
        private boolean selected;
        private int swatch;
        private double glassEngagement;
        PanelButton(int x, int y, int width, int height, net.minecraft.network.chat.Component label, Runnable action, ButtonKind kind, Entry entry) {
            this(x, y, width, height, label, action, kind, entry,
                    motionKey(kind, entry, kind == ButtonKind.OPTION || entry == null || entry.kind == Kind.SLIDER ? label.getString() : ""));
        }
        private PanelButton(int x, int y, int width, int height, Component label, Runnable action, ButtonKind kind, Entry entry, String key) {
            super(x, y, width, height, ui(label), ignored -> activate(key, entry, action), DEFAULT_NARRATION);
            this.kind = kind; this.entry = entry;
            this.key = key;
            this.motion = motion(key, entry);
            this.invoke = () -> activate(key, entry, action);
        }
        @Override protected void extractContents(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
            boolean clipped = clipRowWidget(context,this);
            try { drawAnimatedControl(context,mouseX,mouseY,delta); }
            finally { if (clipped) context.disableScissor(); }
        }
        private void drawAnimatedControl(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
            if (peeking || kind == ButtonKind.INFO || kind == ButtonKind.NAV
                    || kind == ButtonKind.DISCORD || kind == ButtonKind.SWAP
                    || kind == ButtonKind.PROFILE || kind == ButtonKind.BRAND) return;
            paintAlpha = modalAlpha * (kind == ButtonKind.NAV || kind == ButtonKind.CLOSE || kind == ButtonKind.PEEK || colorEntry != null ? 1 : paneAlpha) * rowOpacity(this);
            if (paintAlpha <= 0) return;
            boolean over = isHovered() || isFocused();
            double hover = motion.hover.to(over ? 1 : 0, SettingsMotion.FAST, SettingsMotion.Curve.STANDARD, frameNanos, motionEnabled());
            boolean held = pointerHeld && key.equals(pressedKey) || frameNanos < motion.pulseUntil;
            double pressedScale = kind == ButtonKind.NAV ? .98 : kind == ButtonKind.CLOSE || kind == ButtonKind.PEEK ? .94 : .97;
            boolean glassCircle = kind == ButtonKind.CLOSE || kind == ButtonKind.PEEK;
            double scale = motion.press.to(held ? pressedScale : 1, glassCircle ? 280 : SettingsMotion.PRESS,
                    glassCircle ? SettingsMotion.Curve.GLASS : SettingsMotion.Curve.OUT, frameNanos, motionEnabled());
            if (!motionEnabled()) scale = 1;
            glassEngagement = motion.glass.to(over || held ? 1 : 0, 300, SettingsMotion.Curve.STANDARD, frameNanos, motionEnabled());
            GuiTransform.push(context);
            GuiTransform.translate(context, getX() + getWidth() / 2f, getY() + getHeight() / 2f);
            GuiTransform.scale(context, (float) scale, (float) scale);
            GuiTransform.translate(context, -getX() - getWidth() / 2f, -getY() - getHeight() / 2f);
            try { paintButton(context, hover); } finally { GuiTransform.pop(context); paintAlpha = modalAlpha; }
        }
        private void paintButton(GuiGraphicsExtractor context, double hover) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            if (entry != null && entry.kind == Kind.SUNG_COLOR && preferences.getSungTextColor().mode() != Mode.DEFAULT) {
                drawSungPreview(context, preferences.getSungTextColor(), x, y, w, h);
                if (isFocused() || hover > .05)
                    RoundedGui.smoothOutline(context, x, y, w, h, h / 2, ink(isFocused() ? 0xE0FFFFFF : 0x75FFFFFF));
                return;
            }
            if (kind == ButtonKind.SWATCH) {
                drawSwatch(context, x, y, w, swatch, isFocused() || colorDraft != null && colorDraft.rgb() == (swatch & 0xFFFFFF));
                return;
            }
            if (kind == ButtonKind.CLOSE) {
                if (hover > 0.01) {
                    RoundedGui.smoothFill(context, x, y, w, h, h / 2, ink(SettingsMotion.opacity(BTN_HOVER, hover)));
                }
                if (isFocused()) RoundedGui.smoothOutline(context, x - 2, y - 2, w + 4, h + 4, h / 2 + 2, ink(FOCUS_RING));
                cross(context, x + w / 2, y + h / 2, 4, SettingsMotion.mix(MUTED, INK, hover)); return;
            }
            if (kind == ButtonKind.PEEK) {
                int bg = SettingsMotion.mix(0xFF191920, BTN_HOVER, hover);
                int border = SettingsMotion.mix(0x1AFFFFFF, BTN_BORDER_HOVER, hover);
                RoundedGui.smoothFill(context, x, y, w, h, h / 2, ink(bg));
                RoundedGui.smoothOutline(context, x, y, w, h, h / 2, ink(border));
                if (isFocused()) RoundedGui.smoothOutline(context, x - 2, y - 2, w + 4, h + 4, h / 2 + 2, ink(FOCUS_RING));
                int fg = SettingsMotion.mix(MUTED, ACCENT_LIGHT, hover);
                if (w >= 50) {
                    Component label = ui(getMessage());
                    int tw = (int) Math.round(font.width(label) * .76);
                    int contentW = 10 + 4 + tw;
                    int sx = x + (w - contentW) / 2;
                    SettingsTypography.icon(context, "eye", sx, y + (h - 10) / 2, 10, ink(fg));
                    drawUi(context, label, sx + 14, textY(y + h / 2.0, .76), fg, .76, true);
                } else {
                    SettingsTypography.icon(context, "eye", x + (w - 11) / 2, y + (h - 11) / 2, 11, ink(fg));
                }
                return;
            }
            if (kind == ButtonKind.TOGGLE) {
                boolean on = entry.value.get().equals("@options.on");
                double state = motion.toggle.to(on ? 1 : 0, SettingsMotion.TOGGLE, SettingsMotion.Curve.OUT, frameNanos, motionEnabled());
                int offTrack = SettingsMotion.mix(0xFF1F1F28, 0xFF292936, hover);
                int onTrack = SettingsMotion.mix(ACCENT, ACCENT_HOVER, hover);
                int track = SettingsMotion.mix(offTrack, onTrack, state);
                int border = SettingsMotion.mix(SettingsMotion.mix(0xFF323240, 0xFF454558, hover), 0x55C4B5FD, state);
                RoundedGui.smoothFill(context, x, y, 32, 18, 9, ink(track));
                RoundedGui.smoothOutline(context, x, y, 32, 18, 9, ink(border));
                int knob = x + 3 + (int) Math.round(14 * state);
                RoundedGui.smoothFill(context, knob, y + 4, 12, 12, 6, ink(0x40000000));
                RoundedGui.smoothFill(context, knob, y + 3, 12, 12, 6,
                        ink(SettingsMotion.mix(SettingsMotion.mix(0xFFB4B4C2, 0xFFE2E2EC, hover), 0xFFFFFFFF, state)));
                if (isFocused()) RoundedGui.smoothOutline(context, x - 2, y - 2, 36, 22, 11, ink(FOCUS_RING));
                return;
            }
            if (kind == ButtonKind.GROUP) {
                int cx = x + w / 2, cy = y + h / 2;
                if (hover > 0.01) {
                    RoundedGui.smoothFill(context, x, y, w, h, h / 2, ink(SettingsMotion.opacity(BTN_HOVER, hover)));
                }
                boolean expanded = entry.value.get().contains("collapse");
                double rotation = motion.expand.to(expanded ? 1 : 0, SettingsMotion.FAST, SettingsMotion.Curve.OUT, frameNanos, motionEnabled());
                SettingsTypography.icon(context, "chevron:" + (int) Math.round(rotation * 16), cx - 6, cy - 6, 12, ink(SettingsMotion.mix(ACCENT_LIGHT, 0xFFFFFFFF, hover)));
                return;
            }
            if (kind == ButtonKind.PROFILE || kind == ButtonKind.BRAND) {
                return;
            }
            if (kind == ButtonKind.COMMUNITY) {
                int background = active ? SettingsMotion.mix(0xFFB5A1FF, 0xFFCFBEFF, hover) : 0xFF2B243D;
                RoundedGui.smoothFill(context, x, y, w, h, h / 2, ink(background));
                if (isFocused()) RoundedGui.smoothOutline(context, x - 1, y - 1, w + 2, h + 2, h / 2, ink(FOCUS_RING));
                var label = ui(getMessage());
                String visible = font.substrByWidth(label, Math.max(1, (int) ((w - 8) / .76))).getString();
                int labelWidth = (int) Math.round(font.width(ui(Component.literal(visible))) * .76);
                drawUi(context, Component.literal(visible), x + (w - labelWidth) / 2, textY(y + h / 2.0, .76),
                        active ? 0xFF1F1635 : ACCENT_LIGHT, .76, true);
                return;
            }
            boolean choiceOpen = entry != null && entry.kind == Kind.CHOICE && entry.key.equals(expandedChoice) && !choiceClosing;
            double activeAlpha = active ? 1 : .45;
            paintAlpha *= activeAlpha;
            if (kind == ButtonKind.OPTION) {
                int bg = selected ? SettingsMotion.mix(ACCENT_SOFT, 0xFF312852, hover)
                        : SettingsMotion.opacity(0xFF221E33, hover);
                if ((bg >>> 24) > 2) RoundedGui.smoothFill(context, x, y, w, h, h / 2, ink(bg));
                if (selected) RoundedGui.smoothOutline(context, x, y, w, h, h / 2, ink(0x888B7CF6));
            } else {
                int bg = choiceOpen ? SettingsMotion.mix(ACCENT_SOFT, 0xFF312852, hover)
                        : SettingsMotion.mix(BTN_IDLE, BTN_HOVER, hover);
                int border = choiceOpen ? 0xAA8B7CF6 : SettingsMotion.mix(BTN_BORDER, BTN_BORDER_HOVER, hover);
                RoundedGui.smoothFill(context, x, y, w, h, h / 2, ink(bg));
                RoundedGui.smoothOutline(context, x, y, w, h, h / 2, ink(border));
            }
            if (isFocused() && !choiceOpen) RoundedGui.smoothOutline(context, x - 2, y - 2, w + 4, h + 4, h / 2 + 2, ink(FOCUS_RING));
            if (entry != null && entry.kind == Kind.COLOR) {
                drawSwatch(context, x + 7, y + (h - 11) / 2, 11, 0xFF000000 | entry.selected.getAsInt(), false);
                x += 15;
                w -= 15;
            }
            boolean isChoice = entry != null && entry.kind == Kind.CHOICE;
            net.minecraft.network.chat.Component label = ui(getMessage());
            int avail = Math.max(16, (int) ((w - (isChoice ? 24 : 14)) / .80));
            String value = font.substrByWidth(label, avail).getString();
            net.minecraft.network.chat.Component visible = ui(net.minecraft.network.chat.Component.literal((kind == ButtonKind.OPTION && selected ? "✓ " : "") + value));
            int labelColor = !active ? MUTED
                    : (kind == ButtonKind.OPTION && selected) || choiceOpen ? ACCENT_LIGHT
                    : SettingsMotion.mix(INK, 0xFFFFFFFF, hover);
            if (isChoice) {
                drawUi(context, visible, x + 9, textY(y + h / 2.0, .80), labelColor, .80, false);
                SettingsTypography.icon(context, choiceOpen ? "chevron:16" : "chevron:0",
                        x + w - 16, y + (h - 9) / 2, 9, ink(SettingsMotion.mix(ACCENT_LIGHT, 0xFFFFFFFF, choiceOpen ? 1 : hover)));
            } else {
                drawUi(context, visible, x + (int) ((w - font.width(visible) * .80) / 2),
                        textY(y + h / 2.0, .80), labelColor, .80, kind == ButtonKind.OPTION && selected);
            }
        }
    }
    private final class RangeSlider extends Button {
        private final Entry entry;
        private boolean upper;
        private double grabOffset;

        RangeSlider(int x, int width, Entry entry) {
            super(x, 0, width, 22, Component.empty(), ignored -> { }, DEFAULT_NARRATION);
            this.entry = entry;
            updateLabel();
        }

        private int left() { return getX() + 6; }
        private int trackWidth() { return getWidth() - 12; }

        // Leave more room for adjustments near the player while still allowing flight distances.
        private double thumbX(double value) {
            return left() + trackWidth() * Math.sqrt((value - entry.min) / (entry.max - entry.min));
        }

        private void updateLabel() {
            setMessage(Component.translatable(entry.key + ".value", Math.round(entry.number.getAsDouble()),
                    Math.round(entry.upperNumber.getAsDouble())));
        }

        private void change(double value) {
            double before = upper ? entry.upperNumber.getAsDouble() : entry.number.getAsDouble();
            if (upper) entry.setUpperNumber.accept(value);
            else entry.setNumber.accept(value);
            if (before != (upper ? entry.upperNumber.getAsDouble() : entry.number.getAsDouble())) saveDelay = 10;
            updateLabel();
        }

        void press(double x, double y) {
            double near = thumbX(entry.number.getAsDouble()), far = thumbX(entry.upperNumber.getAsDouble());
            if (far - near < 8 && Math.abs(x - near) <= 5 && Math.abs(x - far) <= 5)
                upper = y >= getY() + 21;
            else if (Math.abs(near - far) < 1) upper = x > far;
            else upper = Math.abs(x - far) < Math.abs(x - near);
            double thumb = upper ? far : near;
            grabOffset = Math.abs(x - thumb) <= 5 ? x - thumb : 0;
            if (Math.abs(x - thumb) > 5) moveTo(x);
        }

        void moveTo(double x) {
            double fraction = Math.clamp((x - grabOffset - left()) / trackWidth(), 0, 1);
            change(Math.round(entry.min + fraction * fraction * (entry.max - entry.min)));
        }

        boolean key(int key) {
            switch (key) {
                case InputConstants.KEY_SPACE, InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> upper = !upper;
                case InputConstants.KEY_LEFT, InputConstants.KEY_RIGHT -> {
                    double value = upper ? entry.upperNumber.getAsDouble() : entry.number.getAsDouble();
                    change(Math.round(value) + (key == InputConstants.KEY_LEFT ? -entry.step : entry.step));
                }
                default -> { return false; }
            }
            return true;
        }

        @Override protected void extractContents(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
            if (peeking) return;
            boolean clipped = clipRowWidget(context, this);
            paintAlpha = modalAlpha * paneAlpha * rowOpacity(this);
            try {
                int y = getY(), near = (int) Math.round(thumbX(entry.number.getAsDouble()));
                int far = (int) Math.round(thumbX(entry.upperNumber.getAsDouble()));
                var label = ui(getMessage());
                boolean hot = isHovered() || isFocused() || draggedRange == this;
                drawUi(context, label, getX() + (int) ((getWidth() - font.width(label) * .74) / 2),
                        textY(y + 4, .74), hot ? 0xFFFFFFFF : ACCENT_LIGHT, .74, false);
                RoundedGui.smoothFill(context, left(), y + 15, trackWidth(), 3, 1, ink(0xFF23232E));
                if (far > near) RoundedGui.smoothFill(context, near, y + 15, far - near, 3, 1, ink(ACCENT));
                boolean joined = far - near < 8;
                drawThumb(context, near, y + (joined ? 14 : 16), !upper);
                drawThumb(context, far, y + (joined ? 18 : 16), upper);
            } finally {
                paintAlpha = modalAlpha;
                if (clipped) context.disableScissor();
            }
        }

        private void drawThumb(GuiGraphicsExtractor context, int x, int y, boolean selected) {
            RoundedGui.smoothFill(context, x - 4, y - 4, 8, 8, 4, ink(0xFFFFFFFF));
            RoundedGui.smoothOutline(context, x - 4, y - 4, 8, 8, 4, ink(0x888B7CF6));
            if (selected && (isFocused() || draggedRange == this))
                RoundedGui.smoothOutline(context, x - 6, y - 6, 12, 12, 6, ink(FOCUS_RING));
        }
    }

    private final class SettingSlider extends AbstractSliderButton {
        private final Entry entry;
        private final SettingsMotion.Tween thumb = new SettingsMotion.Tween(1);
        SettingSlider(int x, int y, int width, Entry entry) {
            super(x, y, Math.max(24, width), 20, ui(text(entry.value.get())), (entry.number.getAsDouble() - entry.min) / (entry.max - entry.min)); this.entry = entry;
        }
        @Override protected void updateMessage() { if (entry != null) setMessage(ui(text(entry.value.get()))); }
        @Override protected void applyValue() { setNumber(entry, entry.min + value * (entry.max - entry.min), false); }
        void refresh() { value = (entry.number.getAsDouble() - entry.min) / (entry.max - entry.min); updateMessage(); }
        @Override public void extractWidgetRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
            boolean clipped = clipRowWidget(context,this);
            try { drawAnimatedControl(context,mouseX,mouseY,delta); }
            finally { if (clipped) context.disableScissor(); }
        }
        private void drawAnimatedControl(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
            if (peeking) return;
            int x = getX(), y = getY(), w = getWidth();
            Component label = ui(getMessage());
            paintAlpha = modalAlpha * paneAlpha * rowOpacity(this);
            if (paintAlpha <= 0) return;
            boolean over = isHovered() || isFocused();
            drawUi(context, label, x + (int) ((w - font.width(label) * .74) / 2), textY(y + 4, .74), over ? 0xFFFFFFFF : ACCENT_LIGHT, .74, false);
            RoundedGui.smoothFill(context, x + 4, y + 14, w - 8, 3, 1, ink(0xFF23232E));
            int knob = x + 4 + (int) Math.round((w - 8) * value);
            RoundedGui.smoothFill(context, x + 4, y + 14, Math.max(1, knob - x - 4), 3, 1, ink(over ? ACCENT_HOVER : ACCENT));
            double size = thumb.to(pointerHeld && over ? .92 : over ? 1.15 : 1, SettingsMotion.PRESS,
                    SettingsMotion.Curve.EASE, frameNanos, motionEnabled());
            int diameter = (int) Math.round(8 * size);
            RoundedGui.smoothFill(context, knob - diameter / 2, y + 15 - diameter / 2, diameter, diameter, diameter / 2, ink(0xFFFFFFFF));
            RoundedGui.smoothOutline(context, knob - diameter / 2, y + 15 - diameter / 2, diameter, diameter, diameter / 2, ink(over ? ACCENT : 0x668B7CF6));
            if (isFocused()) RoundedGui.smoothOutline(context, x - 2, y - 2, w + 4, 24, 7, ink(FOCUS_RING));
        }
    }
    private final class SearchField extends EditBox {
        private int visibleStart;
        private Entry binding;
        SearchField(int x, int y, int width, int height) {
            super(LyricsConfigScreen.this.font, x, y, width, height, Component.translatable("config.relaylyrics.settings.search"));
            setMaxLength(96); setBordered(false);
        }
        SearchField(int x, int y, int width, int height, Entry binding) {
            this(x,y,width,height); this.binding = binding;
        }
        private double inputScale() { return this == colorHex ? .72 : .82; }
        private String displayInput() {
            String raw = getValue();
            return binding != null && binding.masked ? "•".repeat(raw.length()) : raw;
        }
        @Override public void extractWidgetRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
            boolean clipped = clipRowWidget(context,this);
            try { drawAnimatedControl(context,mouseX,mouseY,delta); }
            finally { if (clipped) context.disableScissor(); }
        }
        private void drawAnimatedControl(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
            if (peeking) return;
            paintAlpha = modalAlpha * (binding == null || this == colorHex ? 1 : paneAlpha * rowOpacity(this));
            if (paintAlpha <= 0) return;
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            int radius = binding == null && this != colorHex ? h / 2 : 8;
            RoundedGui.smoothFill(context, x, y, w, h, radius, ink(isFocused() ? 0xFF191824 : 0xFF15151C));
            int outline = this == colorHex && !colorApply.active ? 0xAAFF8294 : isFocused() ? ACCENT : CARD_BORDER;
            RoundedGui.smoothOutline(context, x, y, w, h, radius, ink(outline));
            if (this == colorHex) drawUi(context, Component.literal("HEX"), x + 5, textY(y + h / 2.0, .7), MUTED, .7, true);
            else SettingsTypography.icon(context, binding == null ? "search" : "CONNECTION", x + 7, y + h / 2 - 5, 11, ink(isFocused() ? ACCENT_LIGHT : MUTED));
            double scale = inputScale();
            int textLeft = this == colorHex ? 29 : 23;
            int available = Math.max(20, (int) ((w - (this == colorHex ? 34 : 30)) / scale));
            String input = displayInput();
            int cursor = getCursorPosition();
            visibleStart = Math.clamp(visibleStart, 0, input.length());
            if (cursor < visibleStart) visibleStart = cursor;
            while (visibleStart < cursor && font.width(ui(Component.literal(input.substring(visibleStart, cursor)))) > available) visibleStart++;
            int end = visibleStart;
            while (end < input.length() && font.width(ui(Component.literal(input.substring(visibleStart, end + 1)))) <= available) end++;
            String visible = input.substring(visibleStart, end);
            Component shown = input.isEmpty() ? net.minecraft.network.chat.Component.translatable(this == colorHex ? "config.relaylyrics.color.hex" : binding == null ? "config.relaylyrics.settings.search" : binding.key + ".placeholder") : net.minecraft.network.chat.Component.literal(visible);
            String trimmed = font.substrByWidth(ui(shown), available).getString();
            String selected = getHighlighted();
            if (!selected.isEmpty()) {
                int selectionStart = getValue().startsWith(selected, cursor) ? cursor : cursor - selected.length();
                int selectionEnd = selectionStart + selected.length();
                int a = Math.clamp(selectionStart, visibleStart, end), b = Math.clamp(selectionEnd, visibleStart, end);
                int left = x + textLeft + (int) Math.round(font.width(ui(net.minecraft.network.chat.Component.literal(input.substring(visibleStart, a)))) * scale);
                int right = x + textLeft + (int) Math.round(font.width(ui(net.minecraft.network.chat.Component.literal(input.substring(visibleStart, b)))) * scale);
                if (right > left) context.fill(left, y + h / 2 - 6, right, y + h / 2 + 6, ink(0x558B7CF6));
            }
            drawUi(context, net.minecraft.network.chat.Component.literal(trimmed), x + textLeft, textY(y + h / 2.0, scale), input.isEmpty() ? TERTIARY : INK, scale, false);
            if (isFocused() && System.currentTimeMillis() / 500 % 2 == 0) {
                int at = x + textLeft + (int) Math.round(font.width(ui(net.minecraft.network.chat.Component.literal(input.substring(visibleStart, Math.clamp(cursor, visibleStart, end))))) * scale);
                context.fill(at, y + h / 2 - 6, at + 1, y + h / 2 + 6, ink(ACCENT_LIGHT));
            }
        }
        int cursorAt(double mouseX) {
            String value = displayInput();
            int start = Math.clamp(visibleStart, 0, value.length());
            int textLeft = this == colorHex ? 29 : 23;
            double target = (mouseX - getX() - textLeft) / inputScale();
            for (int index = start; index < value.length(); index++) {
                int before = font.width(ui(net.minecraft.network.chat.Component.literal(value.substring(start, index))));
                int after = font.width(ui(net.minecraft.network.chat.Component.literal(value.substring(start, index + 1))));
                if (target < (before + after) / 2.0) return index;
            }
            return value.length();
        }
    }
    private static final String COMMUNITY = "config.relaylyrics.community.";

    private void selectWorldTab(boolean editor) {
        if (worldStudioTab == editor) return;
        worldStudioTab = editor;
        snapScroll(0);
        closeChoice();
        rebuild();
    }

    private void buildCommunity() {
        var account = PresencePlatform.profileAccount();
        var owner = account == null ? null : account.uuid();
        if (!java.util.Objects.equals(owner, communityOwner)) {
            communityOwner = owner;
            clearCommunityAvatars();
            dev.relaylyrics.client.studio.StudioCommunityPreview.clear();
            communityHover.clear();
            communityPage = null;
            communityIndex = communityOffset = 0;
            communityApplying = null;
            communityAppliedCode = null;
            communityErrorCode = null;
            communityNotice = "";
            communityLoading = false;
        }
        if (owner == null) {
            communityNotice = "signin";
            return;
        }
        if (communityPage == null && !communityLoading && communityNotice.isEmpty()) loadCommunity(0, false);
        if (communityPage == null || communityPage.cards().isEmpty()) {
            if (!communityLoading) addPanelButton(Component.translatable(COMMUNITY + "retry"),
                    rowLeft, listTop + 24, Math.min(100, rowWidth), 18,
                    () -> { loadCommunity(communityOffset, false); rebuild(); }, ButtonKind.OPTION, null);
            return;
        }

        var grid = communityGrid();
        var cards = communityPage.cards();
        communityIndex = Math.min(communityIndex / grid.pageSize(), (cards.size() - 1) / grid.pageSize()) * grid.pageSize();
        for (int slot = 0; slot < grid.pageSize() && communityIndex + slot < cards.size(); slot++) {
            var card = cards.get(communityIndex + slot);
            int x = rowLeft + slot % grid.columns() * (grid.cardWidth() + 6);
            int y = listTop + slot / grid.columns() * (grid.cardHeight() + 6);
            var tile = new CommunityTile(card, x, y, grid.cardWidth(), grid.cardHeight());
            communityTiles.add(tile);
            boolean installed = dev.relaylyrics.client.studio.LyricaStudioRuntime.hasWebPreset()
                    && card.code().equals(preferences.webPresetCode()) && owner.toString().equals(preferences.webPresetOwner());
            boolean applying = card.code().equals(communityApplying);
            String label = installed ? "installed" : applying ? "downloading" : "apply";
            var button = addRenderableWidget(new PanelButton(x + 4, y + tile.height() - 20, tile.width() - 8, 16,
                    Component.translatable(COMMUNITY + label), () -> applyCommunity(card),
                    ButtonKind.COMMUNITY, null, "community:" + card.code()));
            button.active = !installed && !communityLoading && communityApplying == null;
            button.selected = installed;
        }

        communityPageLabel = "";
        if (communityOffset == 0 && cards.size() <= grid.pageSize() && communityPage.nextOffset() == null) return;
        int footerY = listBottom - 18;
        int pageSize = Math.max(1, grid.pageSize());
        int currentPageNum = (communityOffset + communityIndex) / pageSize + 1;
        int knownPages = Math.max(currentPageNum, (communityOffset + cards.size() + pageSize - 1) / pageSize);
        communityPageLabel = currentPageNum + " de " + knownPages + (communityPage.nextOffset() != null ? "+" : "");
        int labelW = Math.max(28, (int) Math.ceil(font.width(ui(Component.literal(communityPageLabel))) * .74));
        int arrowW = 18;
        int rightArrowX = rowLeft + rowWidth - arrowW;
        int leftArrowX = rightArrowX - labelW - 10 - arrowW;
        communityPageLabelLeft = leftArrowX + arrowW;
        communityPageLabelRight = rightArrowX;
        communityPageFooterY = footerY;
        var previous = addPanelButton(Component.literal("‹"), leftArrowX, footerY,
                arrowW, 16, () -> moveCommunity(-1), ButtonKind.OPTION, null);
        var next = addPanelButton(Component.literal("›"), rightArrowX, footerY,
                arrowW, 16, () -> moveCommunity(1), ButtonKind.OPTION, null);
        boolean busy = communityLoading || communityApplying != null;
        previous.active = !busy && (communityIndex > 0 || communityOffset > 0);
        next.active = !busy && (communityIndex + grid.pageSize() < cards.size() || communityPage.nextOffset() != null);
    }

    private StudioCommunity.Grid communityGrid() {
        return StudioCommunity.Grid.fit(rowWidth, listBottom - listTop - (communityNotice.isEmpty() ? 23 : 39));
    }

    private void moveCommunity(int direction) {
        if (communityPage == null || communityLoading || communityApplying != null) return;
        int next = communityIndex + direction * communityGrid().pageSize();
        communityNotice = "";
        if (next >= 0 && next < communityPage.cards().size()) {
            communityIndex = next;
            communityPageChangedNanos = now();
        } else if (direction < 0 && communityOffset > 0) {
            loadCommunity(Math.max(0, communityOffset - StudioCommunity.PAGE_LIMIT), true);
        } else if (direction > 0 && communityPage.nextOffset() != null) {
            loadCommunity(communityPage.nextOffset(), false);
        }
        rebuild();
    }

    private void loadCommunity(int offset, boolean lastPage) {
        var owner = communityOwner;
        communityNotice = "";
        communityLoading = true;
        ProfileReporter.loadCommunity(offset).whenComplete((page, error) -> Minecraft.getInstance().execute(() -> {
            if (!java.util.Objects.equals(communityOwner, owner)) return;
            communityLoading = false;
            if (error == null) {
                clearCommunityAvatars();
                communityPage = page;
                communityOffset = offset;
                communityIndex = lastPage ? Math.max(0, page.cards().size() - 1) : 0;
                communityPageChangedNanos = now();
            } else {
                communityNotice = communityError(error);
            }
            refreshCommunity();
        }));
    }

    private void applyCommunity(StudioCommunity.Card card) {
        if (communityLoading || communityApplying != null || communityOwner == null) return;
        var owner = communityOwner;
        communityApplying = card.code();
        communityApplyStartedNanos = now();
        communityNotice = "";
        ProfileReporter.downloadCommunity(card.code()).whenComplete((preset, error) -> Minecraft.getInstance().execute(() -> {
            if (!java.util.Objects.equals(communityOwner, owner)) return;
            communityApplying = null;
            if (error != null) {
                communityNotice = communityError(error);
                communityErrorCode = card.code();
                communityErrorNanos = now();
            } else if (!ProfileReporter.applyCommunity(preset, owner)) {
                communityNotice = "invalid";
                communityErrorCode = card.code();
                communityErrorNanos = now();
            } else {
                communityAppliedCode = card.code();
                communityAppliedNanos = now();
                communityErrorCode = null;
            }
            refreshCommunity();
        }));
        rebuild();
    }

    private void refreshCommunity() {
        if (Minecraft.getInstance().gui.screen() == this && isCommunityTabActive()) rebuild();
    }

    private static String communityError(Throwable error) {
        return switch (StudioCommunity.RequestError.statusOf(error)) {
            case 401 -> "signin";
            case 403 -> "access";
            case 404 -> "missing";
            case 422 -> "invalid";
            default -> "unavailable";
        };
    }

    private void drawCommunity(GuiGraphicsExtractor context, int mouseX, int mouseY) {
        double baseAlpha = modalAlpha * paneAlpha;
        long nowNanos = now();
        double dt = communityLastFrameNanos == 0 ? 1.0 / 60.0
                : Math.clamp((nowNanos - communityLastFrameNanos) / 1_000_000_000.0, 0.001, 0.05);
        communityLastFrameNanos = nowNanos;
        double pageElapsed = communityPageChangedNanos == 0 ? 10.0 : (nowNanos - communityPageChangedNanos) / 1_000_000_000.0;
        for (int idx = 0; idx < communityTiles.size(); idx++) {
            var tile = communityTiles.get(idx);
            var card = tile.card();
            double p = Math.clamp((pageElapsed - idx * 0.022) / 0.20, 0.0, 1.0);
            double eased = 1.0 - Math.pow(1.0 - p, 3.0);
            paintAlpha = baseAlpha * eased;
            boolean hovered = mouseX >= tile.x() && mouseX < tile.x() + tile.width()
                    && mouseY >= tile.y() && mouseY < tile.y() + tile.height();
            double prevHover = communityHover.getOrDefault(card.code(), 0.0);
            double hover = prevHover + ((hovered ? 1.0 : 0.0) - prevHover) * Math.min(1.0, dt * 10.0);
            communityHover.put(card.code(), hover);

            int x = tile.x(), y = tile.y() + (int) Math.round((1.0 - eased) * 3.0), w = tile.width(), h = tile.height();
            int cardBg = dev.relaylyrics.client.studio.particles.CustomParticlePool.lerpRgb(0x18171E, 0x1D1B27, hover);
            int borderCol = dev.relaylyrics.client.studio.particles.CustomParticlePool.lerpRgb(0x363442, 0xA998FF, hover * 0.72);
            int borderAlpha = (int) Math.round(0x38 + hover * 0x48);
            RoundedGui.smoothFill(context, x, y, w, h, 7, ink(0xFF000000 | cardBg));
            RoundedGui.smoothOutline(context, x, y, w, h, 7, ink((borderAlpha << 24) | borderCol));
            boolean showTitle = h >= 59;
            boolean showAuthor = h >= 65;
            int previewH = h - (showAuthor ? 48 : showTitle ? 37 : 24);
            if (previewH <= 0) continue;
            drawCommunityFrame(context, card, x + 4, y + 4, w - 8, previewH);
            if (showTitle) {
                String title = font.substrByWidth(ui(Component.literal(card.name())), Math.max(1, (int) ((w - 18) / .72))).getString();
                drawUi(context, Component.literal(title), x + 8, y + previewH + 7, INK, .72, true);
                if (showAuthor) drawCommunityAuthor(context, card, x + 8, y + previewH + 17, w - 16);
            }
            int bx = x + 4, by = tile.y() + h - 20, bw = w - 8;
            if (card.code().equals(communityApplying)) {
                double elapsed = (nowNanos - communityApplyStartedNanos) / 1_000_000_000.0;
                double fillFrac = 0.88 * (1.0 - Math.exp(-elapsed * 2.2));
                RoundedGui.smoothFill(context, bx, by, bw, 16, 4, ink(0xDD211E30));
                int fillW = Math.max(8, (int) Math.round(bw * fillFrac));
                RoundedGui.smoothFill(context, bx, by, fillW, 16, 4, ink(0xAA7C6AF0));
                RoundedGui.smoothOutline(context, bx, by, bw, 16, 4, ink(0x88C4B5FD));
                String dlText = "Baixando…";
                int tw = (int) Math.round(font.width(ui(Component.literal(dlText))) * .66);
                int cx = bx + (bw - tw - 10) / 2;
                double spin = elapsed * 6.5;
                for (int d = 0; d < 4; d++) {
                    double a = spin + d * Math.PI * 0.5;
                    int dx = cx + 3 + (int) Math.round(Math.cos(a) * 2.6);
                    int dy = by + 7 + (int) Math.round(Math.sin(a) * 2.6);
                    RoundedGui.smoothFill(context, dx, dy, 2, 2, 1, ink(d == 0 ? 0xFFFFFFFF : 0x88C4B5FD));
                }
                drawUi(context, Component.literal(dlText), cx + 10, by + 5, 0xFFF3EEFF, .66, true);
            } else if (card.code().equals(communityAppliedCode) && (nowNanos - communityAppliedNanos) < 2_200_000_000L) {
                double age = (nowNanos - communityAppliedNanos) / 1_000_000_000.0;
                double fade = age < 0.16 ? age / 0.16 : Math.max(0.0, 1.0 - (age - 1.5) / 0.7);
                double pop = age < 0.37 ? (age < 0.17 ? 0.7 + (age / 0.17) * 0.55 : 1.25 - ((age - 0.17) / 0.20) * 0.25) : 1.0;
                double oldA = paintAlpha;
                paintAlpha = baseAlpha * fade;
                RoundedGui.smoothFill(context, bx, by, bw, 16, 4, ink(0xEE1D5B45));
                RoundedGui.smoothOutline(context, bx, by, bw, 16, 4, ink(0xFF4ADE80));
                String okText = "Aplicado!";
                int tw = (int) Math.round(font.width(ui(Component.literal(okText))) * .66);
                int iconX = bx + (bw - tw - 12) / 2;
                drawUi(context, Component.literal("✓"), iconX, by + 5, 0xFF86EFAC, .68 * pop, true);
                drawUi(context, Component.literal(okText), iconX + 10, by + 5, 0xFFFFFFFF, .66, true);
                if (age < 0.42) {
                    double spT = age / 0.42;
                    double dist = 5.0 + spT * 9.0;
                    paintAlpha = baseAlpha * (spT < 0.25 ? spT / 0.25 : 1.0 - (spT - 0.25) / 0.75);
                    for (int s = 0; s < 6; s++) {
                        double ang = Math.toRadians(s * 60.0 + 15.0);
                        int sx = iconX + 3 + (int) Math.round(Math.cos(ang) * dist);
                        int sy = by + 7 + (int) Math.round(Math.sin(ang) * dist);
                        RoundedGui.smoothFill(context, sx, sy, 2, 2, 1, ink(0xFF86EFAC));
                    }
                }
                paintAlpha = oldA;
            } else if (card.code().equals(communityErrorCode) && (nowNanos - communityErrorNanos) < 900_000_000L) {
                double age = (nowNanos - communityErrorNanos) / 1_000_000_000.0;
                int shake = age < 0.28 ? (int) Math.round(Math.sin(age * Math.PI * 14.0) * 2.0) : 0;
                RoundedGui.smoothOutline(context, bx + shake, by, bw, 16, 4, ink(0xCCE1708A));
            }
        }
        paintAlpha = baseAlpha;
        if (!communityPageLabel.isEmpty()) {
            RoundedGui.smoothFill(context, communityPageLabelLeft - 18, communityPageFooterY,
                    (communityPageLabelRight + 18) - (communityPageLabelLeft - 18), 16, 5, ink(0xAA16151D));
            int lw = (int) Math.round(font.width(ui(Component.literal(communityPageLabel))) * .70);
            int lx = (communityPageLabelLeft + communityPageLabelRight - lw) / 2;
            drawUi(context, Component.literal(communityPageLabel), lx, communityPageFooterY + 5, INK, .70, true);
        }
        if (communityTiles.isEmpty() || !communityNotice.isEmpty() || communityLoading) {
            String status = communityLoading ? "loading" : !communityNotice.isEmpty() ? communityNotice : "empty";
            int y = communityTiles.isEmpty() ? listTop + 5 : listBottom - 34;
            drawUi(context, Component.translatable(COMMUNITY + status), rowLeft, y, MUTED, .75, false);
        }
    }

    private void drawCommunityAuthor(GuiGraphicsExtractor context, StudioCommunity.Card card, int x, int y, int width) {
        int size = 9;
        var avatar = card.authorUuid() == null ? null : communityAvatars.computeIfAbsent(card.authorUuid(), id -> {
            var texture = new dev.relaylyrics.client.music.CoverArtTexture();
            texture.update(card.avatarUrl());
            return texture;
        });
        if (avatar == null || !avatar.draw(context, x, y, size, size, size / 2, paintAlpha)) {
            RoundedGui.smoothFill(context, x, y, size, size, 4, ink(0xFF373440));
            String initial = card.author().isBlank() ? "?" : card.author().substring(0, 1).toUpperCase(java.util.Locale.ROOT);
            drawUi(context, Component.literal(initial), x + 2, y + 1, MUTED, .55, true);
        }
        String author = card.author().isBlank() ? "—" : card.author();
        String trimmed = font.substrByWidth(ui(Component.literal(author)), Math.max(1, (int) ((width - 13) / .60))).getString();
        drawUi(context, Component.literal(trimmed), x + 13, y + 1, MUTED, .60, false);
    }

    private void drawCommunityFrame(GuiGraphicsExtractor context, StudioCommunity.Card card, int x, int y,
                                    int width, int height) {
        if (width < 12 || height < 10) return;
        // Seamless dark stage backdrop matching site .community-live-preview
        RoundedGui.smoothFill(context, x, y, width, height, 5, ink(0xFF101016));
        context.fillGradient(x + 1, y + 1, x + width - 1, y + height - 1, ink(0xFF171422), ink(0xFF101016));

        var preview = dev.relaylyrics.client.studio.StudioCommunityPreview.request(card.code(), ProfileReporter::downloadCommunity);
        String[] words = card.phrase().strip().split("\\s+");
        if (words.length == 0 || (words.length == 1 && words[0].isEmpty())) return;
        double[] mcWidthsNorm = new double[words.length];
        double[] uiWidthsNorm = new double[words.length];
        for (int i = 0; i < words.length; i++) {
            mcWidthsNorm[i] = Math.max(0.3, font.width(words[i]) / 9.0);
            uiWidthsNorm[i] = Math.max(0.3, font.width(ui(Component.literal(words[i]))) / 9.0);
        }
        double seconds = now() / 1_000_000_000.0;
        boolean animate = preferences.isLyricsAnimations();
        var phrase = dev.relaylyrics.client.studio.StudioCommunityPreview.evaluatePhrase(
                preview, card, words, mcWidthsNorm, uiWidthsNorm, seconds, animate);
        if (phrase.glyphs().isEmpty()) return;

        double spanX = Math.max(0.5, phrase.maxX() - phrase.minX());
        double spanY = Math.max(0.8, phrase.maxY() - phrase.minY());
        double unitPx = Math.max(2.4, Math.min(13.5, Math.min((width - 14) / spanX, (height - 12) / spanY)));
        double boxCenterX = x + width * 0.5;
        double boxCenterY = y + height * 0.5;
        double phraseCenterX = (phrase.minX() + phrase.maxX()) * 0.5;
        double phraseCenterY = (phrase.minY() + phrase.maxY()) * 0.5;

        double oldAlpha = paintAlpha;
        GuiTransform.enableScissor(context, x + 1, y + 1, x + width - 1, y + height - 1);
        try {
            for (var g : phrase.glyphs()) {
                paintAlpha = oldAlpha * g.alpha();
                if (paintAlpha <= .02) continue;
                double sx = (unitPx / 9.0) * g.scaleX();
                double sy = (unitPx / 9.0) * g.scaleY();
                double gx = boxCenterX + (g.x() - phraseCenterX) * unitPx;
                double gy = boxCenterY + (g.y() - phraseCenterY) * unitPx;
                double rawW = g.customFont()
                        ? font.width(ui(Component.literal(g.text())))
                        : font.width(g.text());
                double tx = gx - rawW * sx * 0.5;
                double ty = gy - 4.5 * sy;
                if (g.customFont()) {
                    double avgScale = (sx + sy) * 0.5;
                    if (!g.hollow()) {
                        drawUi(context, Component.literal(g.text()), (int) Math.round(tx), (int) Math.round(ty),
                                0xFF000000 | g.faceColor(), avgScale, g.bold());
                    }
                    continue;
                }
                var txt = Component.literal(g.text());
                if (g.bold() && g.italic()) {
                    txt = txt.withStyle(net.minecraft.ChatFormatting.BOLD, net.minecraft.ChatFormatting.ITALIC);
                } else if (g.bold()) {
                    txt = txt.withStyle(net.minecraft.ChatFormatting.BOLD);
                } else if (g.italic()) {
                    txt = txt.withStyle(net.minecraft.ChatFormatting.ITALIC);
                }
                GuiTransform.push(context);
                GuiTransform.translate(context, (float) gx, (float) gy);
                if (Math.abs(g.rotationDegrees()) > 0.05) {
                    GuiTransform.rotate(context, (float) Math.toRadians(g.rotationDegrees()));
                }
                GuiTransform.scale(context, (float) sx, (float) sy);
                int drawX = (int) Math.round(-rawW * 0.5);
                int drawY = -4;
                if (g.is3d() && g.extrudeLayers() > 0) {
                    for (int l = g.extrudeLayers(); l >= 1; l--) {
                        int sc = dev.relaylyrics.client.studio.particles.CustomParticlePool.lerpRgb(0x16141E, g.sideColor(), 0.72);
                        context.text(font, txt, drawX + l, drawY + l, ink(0xFF000000 | sc));
                    }
                } else if (!g.hollow()) {
                    context.text(font, txt, drawX + 1, drawY + 1, ink(0x99000000));
                }
                if (g.outline() || g.hollow()) {
                    int oc = ink(0xFF000000 | g.outlineColor());
                    context.text(font, txt, drawX - 1, drawY, oc);
                    context.text(font, txt, drawX + 1, drawY, oc);
                    context.text(font, txt, drawX, drawY - 1, oc);
                    context.text(font, txt, drawX, drawY + 1, oc);
                }
                if (!g.hollow()) {
                    context.text(font, txt, drawX, drawY, ink(0xFF000000 | g.faceColor()));
                }
                GuiTransform.pop(context);
            }
        } finally {
            paintAlpha = oldAlpha;
            context.disableScissor();
        }
    }

    private void applyStudioScript() {
        String code = studioBuffer.getText();
        var result = dev.relaylyrics.client.studio.LyricaStudioRuntime.applyScript(code);
        if (result.ok()) {
            preferences.setLyricaStudioScript(code);
            savePreferences();
            studioFeedbackError = false;
            studioErrorLine = -1;
            studioFeedback = code.isBlank()
                    ? Component.translatable("config.relaylyrics.lyrica_studio.editor.cleared").getString()
                    : Component.translatable("config.relaylyrics.lyrica_studio.editor.applied").getString();
        } else {
            studioFeedbackError = true;
            studioErrorLine = result.errorLine() > 0 ? result.errorLine() : -1;
            studioFeedback = result.errorMessage();
        }
        refreshValues();
    }

    private void loadNextStudioExample() {
        var example = dev.relaylyrics.client.studio.StudioScriptExamples.at(studioExampleIndex++);
        studioBuffer.setText(example.script());
        studioBufferLoaded = true;
        applyStudioScript();
        if (!studioFeedbackError) {
            studioFeedback = Component.translatable("config.relaylyrics.lyrica_studio.editor.example_loaded", example.name()).getString();
        }
    }

    private void resetStudioScript() {
        studioBuffer.setText("");
        studioBufferLoaded = true;
        studioFeedbackError = false;
        studioErrorLine = -1;
        studioFeedback = Component.translatable("config.relaylyrics.lyrica_studio.editor.cleared").getString();
        preferences.setLyricaStudioScript("");
        savePreferences();
        dev.relaylyrics.client.studio.LyricaStudioRuntime.resetScript();
        refreshValues();
    }

    private void cycleCurvePreset() {
        double[][] presets = {
                {0.22, 1.0, 0.36, 1.0},
                {0.34, 1.56, 0.64, 1.0},
                {0.65, 0.0, 0.35, 1.0},
                {0.16, 1.0, 0.30, 1.0},
                {0.55, 0.055, 0.675, 0.19},
                {0.0, 0.0, 1.0, 1.0}
        };
        curvePresetIdx = (curvePresetIdx + 1) % presets.length;
        bezierX1 = presets[curvePresetIdx][0];
        bezierY1 = presets[curvePresetIdx][1];
        bezierX2 = presets[curvePresetIdx][2];
        bezierY2 = presets[curvePresetIdx][3];
    }

    private void insertBezierIntoScript() {
        String call = String.format(java.util.Locale.ROOT,
                "bezier(%.2f, %.2f, %.2f, %.2f)", bezierX1, bezierY1, bezierX2, bezierY2);
        String cur = studioBuffer.getText();
        if (cur.isBlank()) {
            studioBuffer.setText("on_enter:\n    animate(scale, 0.2, 1.0, duration=0.45, easing=" + call + ")\n");
        } else {
            studioBuffer.insertText("easing=" + call);
        }
        studioFeedbackError = false;
        studioFeedback = call;
    }

    private void togglePreviewPlayback() {
        previewPlaying = !previewPlaying;
        previewLastMs = System.currentTimeMillis();
        if (studioPlayButton != null) {
            studioPlayButton.setMessage(Component.literal(previewPlaying ? "Pause" : "Play"));
        }
    }

    private void updateCurveOrTimelineDrag(double x, double y) {
        if (activeCurveHandle == 1 || activeCurveHandle == 2) {
            double nx = Math.clamp((x - curveGraphX) / Math.max(1.0, curveGraphW), 0.0, 1.0);
            double ny = Math.clamp(1.0 - (y - curveGraphY) / Math.max(1.0, curveGraphH), -0.5, 1.5);
            if (activeCurveHandle == 1) { bezierX1 = nx; bezierY1 = ny; }
            else { bezierX2 = nx; bezierY2 = ny; }
        } else if (activeCurveHandle == 3) {
            double frac = Math.clamp((x - timelineBarX) / Math.max(1.0, timelineBarW), 0.0, 1.0);
            previewTimeSec = frac * 3.0;
        }
    }

    private void drawStudioCurveAndTimeline(GuiGraphicsExtractor context) {
        long nowMs = System.currentTimeMillis();
        double dt = Math.clamp((nowMs - previewLastMs) / 1000.0, 0.0, 0.1);
        previewLastMs = nowMs;
        if (previewPlaying) {
            previewTimeSec = (previewTimeSec + dt) % 3.0;
        }

        int halfW = Math.max(40, (studioBoxW - 14) / 2);
        int graphAreaH = Math.max(32, studioBoxH - 24);
        curveGraphX = studioBoxX + 6;
        curveGraphY = studioBoxY + 4;
        curveGraphW = Math.max(28, halfW - 10);
        curveGraphH = Math.max(24, graphAreaH - 12);

        RoundedGui.smoothFill(context, curveGraphX, curveGraphY, curveGraphW, curveGraphH, 5, ink(0xFF0D0E14));
        RoundedGui.smoothOutline(context, curveGraphX, curveGraphY, curveGraphW, curveGraphH, 5, ink(CARD_BORDER));
        context.fill(curveGraphX, curveGraphY + curveGraphH / 2, curveGraphX + curveGraphW, curveGraphY + curveGraphH / 2 + 1, ink(0x22FFFFFF));
        context.fill(curveGraphX + curveGraphW / 2, curveGraphY, curveGraphX + curveGraphW / 2 + 1, curveGraphY + curveGraphH, ink(0x22FFFFFF));

        for (int i = 0; i <= 40; i++) {
            double u = i / 40.0;
            double val = dev.relaylyrics.client.studio.animation.EasingCurves.sampleCubicBezier(bezierX1, bezierY1, bezierX2, bezierY2, u);
            int px = curveGraphX + (int) Math.round(u * (curveGraphW - 2));
            int py = curveGraphY + (int) Math.round(Math.clamp(1.0 - val, -0.2, 1.2) * (curveGraphH - 2));
            if (py >= curveGraphY && py < curveGraphY + curveGraphH - 1) {
                context.fill(px, py, px + 2, py + 2, ink(ACCENT_LIGHT));
            }
        }
        int p1x = curveGraphX + (int) Math.round(bezierX1 * curveGraphW);
        int p1y = curveGraphY + (int) Math.round(Math.clamp(1.0 - bezierY1, -0.1, 1.1) * curveGraphH);
        int p2x = curveGraphX + (int) Math.round(bezierX2 * curveGraphW);
        int p2y = curveGraphY + (int) Math.round(Math.clamp(1.0 - bezierY2, -0.1, 1.1) * curveGraphH);
        context.fill(p1x - 2, p1y - 2, p1x + 3, p1y + 3, ink(0xFF38BDF8));
        context.fill(p2x - 2, p2y - 2, p2x + 3, p2y + 3, ink(0xFFC084FC));

        String bzText = String.format(java.util.Locale.ROOT, "(%.2f, %.2f, %.2f, %.2f)", bezierX1, bezierY1, bezierX2, bezierY2);
        drawUi(context, Component.literal(bzText), curveGraphX, curveGraphY + curveGraphH + 2, TERTIARY, .64, false);

        int rightX = studioBoxX + halfW + 10;
        int rightW = Math.max(40, studioBoxW - halfW - 12);
        int stageH = Math.max(20, graphAreaH - 24);
        RoundedGui.smoothFill(context, rightX, studioBoxY + 4, rightW, stageH, 5, ink(0xFF0D0E14));
        RoundedGui.smoothOutline(context, rightX, studioBoxY + 4, rightW, stageH, 5, ink(CARD_BORDER));

        var program = dev.relaylyrics.client.studio.LyricaStudioRuntime.engine().animationProgram();
        var s0 = dev.relaylyrics.client.studio.animation.AnimationEvaluator.samplePreview(program, previewTimeSec, 3.0, 0, 2);
        var s1 = dev.relaylyrics.client.studio.animation.AnimationEvaluator.samplePreview(program, previewTimeSec, 3.0, 1, 2);
        if (program.isEmpty()) {
            double e = dev.relaylyrics.client.studio.animation.EasingCurves.sampleCubicBezier(
                    bezierX1, bezierY1, bezierX2, bezierY2, Math.clamp(previewTimeSec / 1.2, 0.0, 1.0));
            s0 = new dev.relaylyrics.client.studio.animation.AnimationEvaluator.PreviewSample(
                    0, (1.0 - e) * 0.6, 0, 0.4 + 0.6 * e, 0.4 + 0.6 * e, (1.0 - e) * -15.0, e, 0xFFFFFF, 0, 0);
            s1 = s0;
        }
        int baseMidY = studioBoxY + 4 + stageH / 2;
        drawUi(context, Component.literal("Lyrica"), rightX + 8 + (int) Math.round(s0.x() * 8), baseMidY - 4 + (int) Math.round(-s0.y() * 6),
                (Math.clamp((int) Math.round(s0.opacity() * 255), 30, 255) << 24) | (s0.color() & 0xFFFFFF),
                Math.clamp(0.75 * s0.scaleX(), 0.35, 1.25), true);
        drawUi(context, Component.literal("Studio"), rightX + rightW / 2 + (int) Math.round(s1.x() * 8), baseMidY - 4 + (int) Math.round(-s1.y() * 6),
                (Math.clamp((int) Math.round(s1.opacity() * 255), 30, 255) << 24) | (s1.color() & 0xFFFFFF),
                Math.clamp(0.75 * s1.scaleX(), 0.35, 1.25), true);

        timelineBarX = rightX;
        timelineBarY = studioBoxY + 4 + stageH + 4;
        timelineBarW = rightW;
        timelineBarH = 10;
        RoundedGui.smoothFill(context, timelineBarX, timelineBarY, timelineBarW, timelineBarH, 3, ink(0xFF1A1B26));
        int enterW = (int) Math.round(timelineBarW * 0.25);
        int exitW = (int) Math.round(timelineBarW * 0.25);
        context.fill(timelineBarX, timelineBarY + 2, timelineBarX + enterW, timelineBarY + timelineBarH - 2, ink(0x6634D399));
        context.fill(timelineBarX + enterW, timelineBarY + 2, timelineBarX + timelineBarW - exitW, timelineBarY + timelineBarH - 2, ink(0x668B7CF6));
        context.fill(timelineBarX + timelineBarW - exitW, timelineBarY + 2, timelineBarX + timelineBarW, timelineBarY + timelineBarH - 2, ink(0x66F43F5E));
        int headX = timelineBarX + (int) Math.round((previewTimeSec / 3.0) * (timelineBarW - 2));
        context.fill(headX, timelineBarY - 1, headX + 2, timelineBarY + timelineBarH + 1, ink(0xFFFFFFFF));

        String timeLbl = String.format(java.util.Locale.ROOT, "%.2fs / 3.00s", previewTimeSec);
        drawUi(context, Component.literal(timeLbl), rightX + Math.min(54, rightW / 2), studioBoxY + studioBoxH - 14, TERTIARY, .68, false);
    }

    private void drawStudioEditor(GuiGraphicsExtractor context) {
        if (studioBoxW <= 0 || studioBoxH <= 0) return;
        int cardX = rowLeft;
        int cardY = studioCardTop;
        int cardW = rowWidth;
        int cardH = Math.max(60, listTop - studioCardTop - 6);
        RoundedGui.smoothFill(context, cardX, cardY, cardW, cardH, 10, ink(CARD));
        RoundedGui.smoothOutline(context, cardX, cardY, cardW, cardH, 10, ink(CARD_BORDER));
        drawUi(context, Component.translatable(studioCurveMode ? "config.relaylyrics.lyrica_studio.curves.title" : "config.relaylyrics.lyrica_studio.editor.title"),
                studioBoxX, cardY + 5, INK, .80, true);
        if (studioCurveMode) {
            drawStudioCurveAndTimeline(context);
            return;
        }
        String cursorInfo = "L" + studioBuffer.cursorLine() + ":C" + studioBuffer.cursorColumn();
        int infoW = (int) Math.ceil(font.width(ui(Component.literal(cursorInfo))) * .70);
        drawUi(context, Component.literal(cursorInfo), studioBoxX + studioBoxW - infoW, cardY + 6, TERTIARY, .70, false);

        RoundedGui.smoothFill(context, studioBoxX, studioBoxY, studioBoxW, studioBoxH, 7,
                ink(studioEditorFocused ? 0xFF14141D : 0xFF101016));
        int boxOutline = studioFeedbackError ? 0xCCF43F5E : studioEditorFocused ? ACCENT : CARD_BORDER;
        RoundedGui.smoothOutline(context, studioBoxX, studioBoxY, studioBoxW, studioBoxH, 7, ink(boxOutline));

        studioMenuRows = 0;
        refreshStudioSuggestions(false);
        int visibleLines = Math.max(1, (studioBoxH - 8) / STUDIO_LINE_HEIGHT);
        var lines = studioBuffer.lines();
        boolean draftChanged = !studioBuffer.getText().equals(studioStyledDraft);
        var styled = studioHighlights(lines);
        int codeX = studioBoxX + STUDIO_GUTTER;
        int codeRight = studioBoxX + studioBoxW - 4;
        int cursorLine = studioBuffer.cursorLine() - 1;
        String cursorText = lines.get(cursorLine);
        int caretOffset = studioCodeXAt(cursorText, styled.get(cursorLine), studioBuffer.cursorColumn() - 1);
        if (draftChanged || studioBuffer.cursor() != studioLastCaret) {
            studioLastCaret = studioBuffer.cursor();
            studioBuffer.ensureCursorVisible(visibleLines);
            if (caretOffset < studioScrollX) studioScrollX = caretOffset;
        }
        studioScrollX = Math.max(studioScrollX, caretOffset - Math.max(1, codeRight - codeX - 3));

        int firstLine = studioBuffer.scrollLine();
        int lineOffset = 0;
        for (int row = 0; row < firstLine; row++) lineOffset += lines.get(row).length() + 1;
        boolean blink = studioEditorFocused && (System.currentTimeMillis() / 500L) % 2L == 0L;
        int selectionStart = studioBuffer.selectionStart(), selectionEnd = studioBuffer.selectionEnd();
        int originX = codeX - studioScrollX;
        for (int row = 0; row < visibleLines && firstLine + row < lines.size(); row++) {
            int index = firstLine + row;
            int y = studioBoxY + 4 + row * STUDIO_LINE_HEIGHT;
            boolean active = studioEditorFocused && index == cursorLine;
            boolean error = index + 1 == studioErrorLine;
            if (active || error) {
                context.fill(studioBoxX + 3, y - 1, codeRight, y + STUDIO_LINE_HEIGHT - 1,
                        ink(error ? 0x2AF43F5E : 0x18AEA1EB));
            }
            String number = Integer.toString(index + 1);
            drawUi(context, Component.literal(number), studioBoxX + 5, y + 1,
                    error ? 0xFFFCA5A5 : active ? ACCENT_LIGHT : TERTIARY, .68, false);
        }

        GuiTransform.enableScissor(context, codeX, studioBoxY + 3, codeRight, studioBoxY + studioBoxH - 3);
        try {
            for (int row = 0; row < visibleLines && firstLine + row < lines.size(); row++) {
                int index = firstLine + row;
                int y = studioBoxY + 4 + row * STUDIO_LINE_HEIGHT;
                String line = lines.get(index);
                var spans = styled.get(index);
                if (selectionStart < selectionEnd && selectionStart <= lineOffset + line.length() && selectionEnd > lineOffset) {
                    int from = Math.max(0, selectionStart - lineOffset);
                    int to = Math.min(line.length(), selectionEnd - lineOffset);
                    int left = originX + studioCodeXAt(line, spans, from);
                    int right = originX + studioCodeXAt(line, spans, to);
                    if (selectionEnd > lineOffset + line.length()) right += 4;
                    if (right > left) context.fill(left, y, right, y + STUDIO_LINE_HEIGHT - 1, ink(0x555B76BD));
                }
                int x = originX;
                for (var span : spans) {
                    if (x >= codeRight) break;
                    if (span.swatch() != null) {
                        context.fill(x + 1, y + 2, x + 9, y + 10, ink(0xFFAAA6BB));
                        context.fill(x + 2, y + 3, x + 8, y + 9, ink(span.swatch() | 0xFF000000));
                        x += STUDIO_SWATCH_WIDTH;
                    }
                    String token = line.substring(span.start(), span.end());
                    drawStudioCode(context, token, x, y + 1, span.tone().color);
                    x += studioCodeWidth(token);
                }
                if (blink && index == cursorLine) {
                    int xCaret = originX + caretOffset;
                    context.fill(xCaret, y, xCaret + 1, y + 10, ink(ACCENT_LIGHT));
                }
                lineOffset += line.length() + 1;
            }
            if (studioBuffer.getText().isEmpty()) {
                drawUi(context, Component.translatable("config.relaylyrics.lyrica_studio.editor.placeholder"),
                        codeX + 3, studioBoxY + 5, TERTIARY, .74, false);
            }
        } finally {
            context.disableScissor();
        }
        int caretRow = cursorLine - firstLine;
        if (caretRow >= 0 && caretRow < visibleLines) {
            drawStudioSuggestions(context, originX + caretOffset, studioBoxY + 4 + caretRow * STUDIO_LINE_HEIGHT);
        }

        var status = dev.relaylyrics.client.studio.LyricaStudioRuntime.engine().status(preferences.isLyricaStudioEnabled());
        boolean runtimeError = status.fallbackActive() && !status.lastError().isBlank();
        String draft = studioBuffer.getText();
        if (!draft.equals(studioCheckedDraft)) {
            studioCheckedDraft = draft;
            studioNotices = dev.relaylyrics.client.studio.StudioEditorHelp.notices(draft);
        }
        String msg = runtimeError ? status.lastError() : studioFeedback;
        boolean warning = !runtimeError && !studioFeedbackError && !studioNotices.isEmpty();
        if (warning) {
            var notice = studioNotices.getFirst();
            msg = Component.translatable("config.relaylyrics.lyrica_studio.editor." + notice.key(),
                    notice.line(), notice.detail()).getString();
            if (studioNotices.size() > 1) msg += " (+" + (studioNotices.size() - 1) + ")";
        }
        boolean showEditorHint = msg.isEmpty() && studioEditorFocused;
        if (showEditorHint) msg = Component.translatable("config.relaylyrics.lyrica_studio.editor.completion").getString();
        if (!msg.isEmpty()) {
            int msgY = studioBoxY + studioBoxH + 26;
            int msgColor = showEditorHint ? TERTIARY : studioFeedbackError || runtimeError ? 0xFFFCA5A5 : warning ? 0xFFFBBF24 : 0xFF86EFAC;
            String trimmedMsg = font.substrByWidth(ui(Component.literal(msg)), (int) (studioBoxW / .70)).getString();
            drawUi(context, Component.literal(trimmedMsg), studioBoxX, msgY, msgColor, .70, false);
        }
    }

    private java.util.List<java.util.List<StudioCodeModel.Span>> studioHighlights(java.util.List<String> lines) {
        String draft = studioBuffer.getText();
        if (!draft.equals(studioStyledDraft)) {
            studioStyledDraft = draft;
            studioStyledLines = lines.stream().map(StudioCodeModel::highlight).toList();
        }
        return studioStyledLines;
    }

    private int studioCodeWidth(String code) {
        return font.width(PlatformTextStyles.withFont(Component.literal(code), STUDIO_CODE_FONT));
    }

    private void drawStudioCode(GuiGraphicsExtractor context, String code, int x, int y, int color) {
        context.text(font, PlatformTextStyles.withFont(Component.literal(code), STUDIO_CODE_FONT), x, y, textInk(color));
    }

    private int studioCodeXAt(String line, java.util.List<StudioCodeModel.Span> spans, int column) {
        int width = 0;
        for (var span : spans) {
            if (column <= span.start()) break;
            if (span.swatch() != null) width += STUDIO_SWATCH_WIDTH;
            width += studioCodeWidth(line.substring(span.start(), Math.min(column, span.end())));
        }
        return width;
    }

    private void refreshStudioSuggestions(boolean manual) {
        if (!studioEditorFocused || studioBuffer.hasSelection()) {
            studioSuggestions = java.util.List.of();
            studioSuggestionCaret = -1;
            studioMenuRows = 0;
            return;
        }
        String draft = studioBuffer.getText();
        int caret = studioBuffer.cursor();
        if (!manual && caret == studioSuggestionCaret && draft.equals(studioSuggestionDraft)) return;
        studioSuggestionDraft = draft;
        studioSuggestionCaret = caret;
        studioSuggestions = StudioCodeModel.suggestions(draft, caret, manual);
        studioSuggestionIndex = 0;
        studioMenuRows = 0;
    }

    private void dismissStudioSuggestions() {
        studioSuggestions = java.util.List.of();
        studioSuggestionDraft = studioBuffer.getText();
        studioSuggestionCaret = studioBuffer.cursor();
        studioMenuRows = 0;
    }

    private void acceptStudioSuggestion(StudioCodeModel.Suggestion suggestion) {
        studioBuffer.replaceRange(suggestion.start(), suggestion.end(), suggestion.insertion());
        studioErrorLine = -1;
        dismissStudioSuggestions();
    }

    private void drawStudioSuggestions(GuiGraphicsExtractor context, int caretX, int caretY) {
        if (studioSuggestions.isEmpty()) return;
        int top = studioBoxY + 3, bottom = studioBoxY + studioBoxH - 3;
        int below = (bottom - caretY - STUDIO_LINE_HEIGHT) / STUDIO_SUGGESTION_HEIGHT;
        int above = (caretY - top) / STUDIO_SUGGESTION_HEIGHT;
        int desired = Math.min(5, studioSuggestions.size());
        boolean down = below >= desired || below >= above;
        studioMenuRows = Math.min(desired, down ? below : above);
        if (studioMenuRows <= 0) return;
        studioMenuFirst = Math.clamp(studioSuggestionIndex - studioMenuRows + 1, 0, studioSuggestions.size() - studioMenuRows);
        int width = 100;
        for (int index = studioMenuFirst; index < studioMenuFirst + studioMenuRows; index++) {
            width = Math.max(width, 21 + studioCodeWidth(studioSuggestions.get(index).label()));
        }
        studioMenuW = Math.min(width, studioBoxW - 8);
        studioMenuX = Math.clamp(caretX, studioBoxX + 4, studioBoxX + studioBoxW - studioMenuW - 4);
        int height = studioMenuRows * STUDIO_SUGGESTION_HEIGHT;
        studioMenuY = down ? caretY + STUDIO_LINE_HEIGHT : caretY - height;
        context.fill(studioMenuX - 1, studioMenuY - 1, studioMenuX + studioMenuW + 1, studioMenuY + height + 1, ink(0xFF514B69));
        GuiTransform.enableScissor(context, studioMenuX, studioMenuY, studioMenuX + studioMenuW, studioMenuY + height);
        try {
            for (int row = 0; row < studioMenuRows; row++) {
                int index = studioMenuFirst + row;
                var suggestion = studioSuggestions.get(index);
                int y = studioMenuY + row * STUDIO_SUGGESTION_HEIGHT;
                context.fill(studioMenuX, y, studioMenuX + studioMenuW, y + STUDIO_SUGGESTION_HEIGHT,
                        ink(index == studioSuggestionIndex ? 0xFF363050 : 0xFF1E1C2A));
                context.fill(studioMenuX + 5, y + 5, studioMenuX + 8, y + 8, ink(suggestion.tone().color));
                drawStudioCode(context, suggestion.label(), studioMenuX + 13, y + 2, INK);
            }
        } finally {
            context.disableScissor();
        }
    }

    private boolean handleStudioEditorKey(int key, int modifiers) {
        boolean ctrl = dev.relaylyrics.client.PlatformInput.shortcut(modifiers);
        refreshStudioSuggestions(false);
        if (key == InputConstants.KEY_ESCAPE) {
            if (studioSuggestions.isEmpty()) {
                studioEditorFocused = false;
                studioSuggestionCaret = -1;
            } else {
                dismissStudioSuggestions();
            }
            return true;
        }
        if (ctrl && (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER)) {
            applyStudioScript();
            dismissStudioSuggestions();
            return true;
        }
        if (ctrl && key == InputConstants.KEY_SPACE) {
            refreshStudioSuggestions(true);
            return true;
        }
        if (!ctrl && !studioSuggestions.isEmpty() && studioMenuRows > 0) {
            if (key == InputConstants.KEY_UP || key == InputConstants.KEY_DOWN) {
                int step = key == InputConstants.KEY_UP ? -1 : 1;
                studioSuggestionIndex = Math.floorMod(studioSuggestionIndex + step, studioSuggestions.size());
                return true;
            }
            if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER || key == InputConstants.KEY_TAB) {
                acceptStudioSuggestion(studioSuggestions.get(studioSuggestionIndex));
                return true;
            }
        }
        if (ctrl && key == InputConstants.KEY_A) {
            studioBuffer.selectAll();
            return true;
        }
        if (ctrl && key == InputConstants.KEY_C) {
            String sel = studioBuffer.hasSelection() ? studioBuffer.selectedText() : studioBuffer.getText();
            Minecraft.getInstance().keyboardHandler.setClipboard(sel);
            return true;
        }
        if (ctrl && key == InputConstants.KEY_V) {
            String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
            if (clip != null && !clip.isEmpty()) {
                studioBuffer.insertText(clip);
                studioErrorLine = -1;
            }
            return true;
        }
        switch (key) {
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> { studioBuffer.newLine(); studioErrorLine = -1; return true; }
            case InputConstants.KEY_TAB -> { studioBuffer.insertText("    "); studioErrorLine = -1; return true; }
            case InputConstants.KEY_BACKSPACE -> { studioBuffer.backspace(); studioErrorLine = -1; return true; }
            case InputConstants.KEY_DELETE -> { studioBuffer.delete(); studioErrorLine = -1; return true; }
            case InputConstants.KEY_LEFT -> { studioBuffer.moveLeft(); return true; }
            case InputConstants.KEY_RIGHT -> { studioBuffer.moveRight(); return true; }
            case InputConstants.KEY_UP -> { studioBuffer.moveUp(); return true; }
            case InputConstants.KEY_DOWN -> { studioBuffer.moveDown(); return true; }
            case InputConstants.KEY_HOME -> { studioBuffer.moveHome(); return true; }
            case InputConstants.KEY_END -> { studioBuffer.moveEnd(); return true; }
            default -> { return false; }
        }
    }

    @Override protected boolean handleCharTyped(char character, int modifiers) {
        if (isStudioTabActive() && studioEditorFocused) {
            if (character >= ' ' && character != 127) {
                studioBuffer.insertChar(character);
                studioErrorLine = -1;
                return true;
            }
        }
        return super.handleCharTyped(character, modifiers);
    }

    private void drawCategoryIcon(GuiGraphicsExtractor context, Category source, int x, int y, int color) {
        if (source != null) SettingsTypography.icon(context, source.name(), x - 1, y - 1, 14, ink(color));
    }
    private void cross(GuiGraphicsExtractor context, int x, int y, int radius, int color) {
        SettingsTypography.icon(context, "close", x - radius - 2, y - radius - 2, radius * 2 + 4, ink(color));
    }
}
