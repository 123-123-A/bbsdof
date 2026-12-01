package com.bbsdof.client.ui;

import com.bbsdof.DofTracks;
import com.bbsdof.DofValues;
import com.bbsdof.IDofClip;
import com.bbsdof.client.DofKeys;
import com.bbsdof.client.DofState;
import mchorse.bbs_mod.film.Film;
import mchorse.bbs_mod.film.replays.Replay;
import mchorse.bbs_mod.ui.film.IUIClipsDelegate;
import mchorse.bbs_mod.ui.film.UIClipsPanel;
import mchorse.bbs_mod.ui.film.UIFilmPanel;
import mchorse.bbs_mod.ui.film.replays.UIReplaysEditor;
import mchorse.bbs_mod.ui.film.utils.keyframes.UIFilmKeyframes;
import mchorse.bbs_mod.ui.framework.UIContext;
import mchorse.bbs_mod.ui.framework.elements.UIElement;
import mchorse.bbs_mod.ui.framework.elements.UISection;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIButton;
import mchorse.bbs_mod.ui.framework.elements.buttons.UICirculate;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIToggle;
import mchorse.bbs_mod.ui.framework.elements.input.UITrackpad;
import mchorse.bbs_mod.ui.framework.elements.input.keyframes.UIKeyframeEditor;
import mchorse.bbs_mod.ui.framework.elements.input.keyframes.UIKeyframeSheet;
import mchorse.bbs_mod.ui.framework.elements.input.keyframes.UIKeyframes;
import mchorse.bbs_mod.ui.framework.elements.input.list.UIList;
import mchorse.bbs_mod.ui.framework.elements.utils.UILabel;
import mchorse.bbs_mod.ui.utils.UIConstants;
import mchorse.bbs_mod.ui.utils.UI;
import mchorse.bbs_mod.utils.clips.Clip;
import mchorse.bbs_mod.utils.clips.Clips;
import mchorse.bbs_mod.utils.colors.Colors;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The lens section appended to BBS' camera clip panels.
 *
 * <p>Every widget edits through {@link IUIClipsDelegate#editMultiple} so the
 * changes land in the undo history and in every selected clip, exactly like the
 * properties BBS ships itself. The fillers keep the widgets in sync while the
 * clip is played back or edited from another panel.</p>
 *
 * <p>The controls are narrower than BBS' default value width: the panel column
 * is only 140 px wide, and a full width control leaves too little room for the
 * label, which BBS then shortens into an ellipsis.</p>
 */
public class UIDofSection extends UISection
{
    private static final int CONTROL_WIDTH = 62;

    private final IDofClip dof;
    private final IUIClipsDelegate editor;

    /** The fold-out list of films' actors, under the tracking toggle. */
    private final UISection entitySection;
    private final UIEntityList entityList;
    /** Shown under the actor bar while the followed model is not being drawn. */
    private final UILabel lostLabel;
    private List<EntityOption> entityOptions = new ArrayList<>();
    /** What the list was built from, so it is rebuilt only when the film's actors change. */
    private String entitySignature;

    /** Built the first time the tracks button is pressed, then reused. */
    private UIKeyframeEditor keyframes;

    public UIDofSection(Clip clip, IUIClipsDelegate editor)
    {
        super(DofKeys.SECTION);

        this.dof = (IDofClip) clip;
        this.editor = editor;

        IDofClip dof = this.dof;

        UIToggle enabled = new UIToggle(DofKeys.ENABLED, (toggle) ->
            editor.editMultiple(dof.dofEnabled(), (value) -> value.set(toggle.getValue())));
        enabled.valueBinding(() -> enabled.setValue(dof.dofEnabled().get()));
        enabled.tooltip(DofKeys.ENABLED_TOOLTIP);

        UICirculate focusMode = new UICirculate((circulate) ->
            editor.editMultiple(dof.dofFocusMode(), (property) -> property.set(circulate.getValue())));
        focusMode.addLabel(DofKeys.FOCUS_MODE_MANUAL);
        focusMode.addLabel(DofKeys.FOCUS_MODE_CENTER);
        focusMode.addLabel(DofKeys.FOCUS_MODE_REGION);
        focusMode.addLabel(DofKeys.FOCUS_MODE_NEAREST);
        focusMode.addLabel(DofKeys.FOCUS_MODE_FARTHEST);
        focusMode.addLabel(DofKeys.FOCUS_MODE_AVERAGE);
        focusMode.addLabel(DofKeys.FOCUS_MODE_POINT);
        focusMode.tooltip(DofKeys.FOCUS_MODE_TOOLTIP);

        UITrackpad focusDistance = new UITrackpad((value) ->
            editor.editMultiple(dof.dofFocusDistance(), (property) -> property.set(value.floatValue())));
        focusDistance.limit(DofValues.FOCUS_DISTANCE_MIN, DofValues.FOCUS_DISTANCE_MAX);
        focusDistance.valueBinding(() -> focusDistance.setValue(dof.dofFocusDistance().get()));
        focusDistance.tooltip(DofKeys.FOCUS_DISTANCE_TOOLTIP);

        UITrackpad focusSpeed = new UITrackpad((value) ->
            editor.editMultiple(dof.dofFocusSpeed(), (property) -> property.set(value.floatValue())));
        focusSpeed.limit(DofValues.FOCUS_SPEED_MIN, DofValues.FOCUS_SPEED_MAX);
        focusSpeed.valueBinding(() -> focusSpeed.setValue(dof.dofFocusSpeed().get()));
        focusSpeed.tooltip(DofKeys.FOCUS_SPEED_TOOLTIP);

        UITrackpad blur = new UITrackpad((value) ->
            editor.editMultiple(dof.dofBlur(), (property) -> property.set(value.floatValue())));
        blur.limit(DofValues.BLUR_MIN, DofValues.BLUR_MAX);
        blur.valueBinding(() -> blur.setValue(dof.dofBlur().get()));
        blur.tooltip(DofKeys.BLUR_TOOLTIP);

        UITrackpad samples = new UITrackpad((value) ->
            editor.editMultiple(dof.dofSamples(), (property) -> property.set(value.intValue())));
        samples.limit(DofValues.SAMPLES_MIN, DofValues.SAMPLES_MAX);
        samples.valueBinding(() -> samples.setValue(dof.dofSamples().get()));
        samples.tooltip(DofKeys.SAMPLES_TOOLTIP);

        UIButton tracks = new UIButton(DofKeys.TRACKS, (button) -> this.openTracks(clip, editor));
        tracks.tooltip(DofKeys.TRACKS_TOOLTIP);

        /* Point mode only: keeps the focus on the clicked block instead of the
         * screen position, so orbiting or moving the camera does not slide it
         * off the subject. */
        UIToggle pointTrack = new UIToggle(DofKeys.POINT_TRACK, (toggle) ->
            editor.editMultiple(dof.dofPointTrack(), (value) -> value.set(toggle.getValue())));
        pointTrack.valueBinding(() -> pointTrack.setValue(dof.dofPointTrack().get()));
        pointTrack.tooltip(DofKeys.POINT_TRACK_TOOLTIP);

        /* Under the tracking toggle: the actor the focus follows. Only replays that
         * carry a form are listed — a replay is what a player adds to a film, and
         * its form is the model that walks through the shot. */
        this.entitySection = new UISection(DofKeys.ENTITY_SECTION);
        this.entitySection.tooltip(DofKeys.ENTITY_SECTION_TOOLTIP);
        /* Folded by default: the bar says an actor can be followed without
         * pushing the lens controls off a narrow panel until one is picked. */
        this.entitySection.setExpanded(false);

        this.entityList = new UIEntityList((list) ->
        {
            String id = list.isEmpty() ? DofValues.DEFAULT_ENTITY_ID : list.get(0).id;

            editor.editMultiple(dof.dofEntityId(), (value) -> value.set(id));
        });
        this.entityList.background().h(UIConstants.LIST_ITEM_HEIGHT * 5);
        this.entityList.scroll.scrollItemSize = UIConstants.LIST_ITEM_HEIGHT;
        this.entitySection.fields.add(this.entityList);

        /* Freshly red, under the actor bar: a parked reticle at the frame edge
         * needs an explanation, otherwise it looks like the tracking broke. */
        this.lostLabel = new UILabel(DofKeys.ENTITY_LOST, Colors.opaque(Colors.RED));
        this.lostLabel.setVisible(false);

        UIElement distanceRow = UI.labelRow(DofKeys.FOCUS_DISTANCE, CONTROL_WIDTH, focusDistance);

        focusMode.valueBinding(() ->
        {
            int mode = Math.max(DofValues.MODE_MANUAL, Math.min(dof.dofFocusMode().get(), DofValues.MODE_LAST));

            focusMode.setValue(mode);
            /* Only manual focusing reads the distance, so hide the row while an
             * automatic mode owns the focus instead of leaving a dead control. */
            distanceRow.setVisible(mode == DofValues.MODE_MANUAL);
            pointTrack.setVisible(mode == DofValues.MODE_POINT);

            boolean tracking = mode == DofValues.MODE_POINT && dof.dofPointTrack().get();

            this.entitySection.setVisible(tracking);
            this.lostLabel.setVisible(tracking && !dof.dofEntityId().get().isEmpty() && DofState.entityLost);
        });

        this.fields.add(
            enabled,
            UI.labelRow(DofKeys.FOCUS_MODE, CONTROL_WIDTH, focusMode),
            distanceRow,
            pointTrack,
            this.entitySection,
            this.lostLabel,
            UI.labelRow(DofKeys.FOCUS_SPEED, CONTROL_WIDTH, focusSpeed),
            UI.labelRow(DofKeys.BLUR, CONTROL_WIDTH, blur),
            UI.labelRow(DofKeys.SAMPLES, CONTROL_WIDTH, samples),
            tracks
        );
    }

    @Override
    public void render(UIContext context)
    {
        if (this.isExpanded() && this.entitySection.isVisible())
        {
            this.refreshEntities();
        }

        super.render(context);
    }

    /**
     * Keeps the actor list in step with the film: replays are added and removed
     * from another panel, so the list is rebuilt only when its contents change,
     * and the selected row follows the value the clip was opened with.
     */
    private void refreshEntities()
    {
        Film film = this.bbsdof$film();

        if (film == null)
        {
            return;
        }

        List<Replay> replays = film.replays.getList();
        StringBuilder signature = new StringBuilder();

        for (Replay replay : replays)
        {
            if (replay.form.get() != null)
            {
                signature.append(replay.getId()).append('\u0000').append(replay.getName()).append('\n');
            }
        }

        if (!signature.toString().equals(this.entitySignature))
        {
            this.entitySignature = signature.toString();

            List<EntityOption> options = new ArrayList<>();

            options.add(new EntityOption(DofValues.DEFAULT_ENTITY_ID, DofKeys.ENTITY_NONE.get()));

            for (Replay replay : replays)
            {
                if (replay.form.get() != null)
                {
                    options.add(new EntityOption(replay.getId(), replay.getName()));
                }
            }

            this.entityOptions = options;
            this.entityList.setList(options);
        }

        String selected = this.dof.dofEntityId().get();
        int index = 0;

        for (int i = 0; i < this.entityOptions.size(); i++)
        {
            if (this.entityOptions.get(i).id.equals(selected))
            {
                index = i;

                break;
            }
        }

        if (this.entityList.getIndex() != index)
        {
            this.entityList.setIndex(index);
        }
    }

    private Film bbsdof$film()
    {
        if (this.editor instanceof UIElement element)
        {
            UIFilmPanel panel = element.getAncestor(UIFilmPanel.class);

            return panel == null ? null : panel.getData();
        }

        return null;
    }

    /**
     * Opens this clip's lens tracks in the clips panel's own timeline, the same
     * way BBS shows the tracks of a keyframe clip. The editor is built here
     * rather than in the constructor because most sections are never opened,
     * and it is rebuilt per clip panel anyway.
     */
    private void openTracks(Clip clip, IUIClipsDelegate editor)
    {
        DofTracks tracks = ((IDofClip) clip).dofTracks();

        if (tracks == null)
        {
            return;
        }

        if (this.keyframes == null)
        {
            this.keyframes = new UIKeyframeEditor((consumer) -> new UIFilmKeyframes(editor, consumer));
            this.keyframes.setUndoId("bbsdof_dof_tracks");
            this.keyframes.view.duration(() -> clip.duration.get());
            this.keyframes.view.rulerRenderer((context) ->
            {
                if (editor instanceof UIClipsPanel panel && clip.getParent() instanceof Clips camera)
                {
                    UIReplaysEditor.renderRuler(context, this.keyframes.view, panel, camera, clip.tick.get());
                }
            });
        }

        UIKeyframes view = this.keyframes.view;

        view.removeAllSheets();
        view.addSheet(new UIKeyframeSheet(DofValues.TRACK_BLUR, DofKeys.TRACK_BLUR, Colors.RED, tracks.blur, null));
        view.addSheet(new UIKeyframeSheet(DofValues.TRACK_SAMPLES, DofKeys.TRACK_SAMPLES, Colors.CYAN, tracks.samples, null));
        view.addSheet(new UIKeyframeSheet(DofValues.TRACK_FOCUS_DISTANCE, DofKeys.TRACK_FOCUS_DISTANCE, Colors.GREEN, tracks.focusDistance, null));
        view.addSheet(new UIKeyframeSheet(DofValues.TRACK_FOCUS_SPEED, DofKeys.TRACK_FOCUS_SPEED, Colors.BLUE, tracks.focusSpeed, null));
        view.addSheet(new UIKeyframeSheet(DofValues.TRACK_FOCUS_MODE, DofKeys.TRACK_FOCUS_MODE, Colors.YELLOW, tracks.focusMode, null));

        editor.embedView(this.keyframes);
        view.resetView();
        view.getGraph().clearSelection();
    }

    /** One row of the actor list: a replay's stable id and its display name. */
    private static class EntityOption
    {
        private final String id;
        private final String name;

        private EntityOption(String id, String name)
        {
            this.id = id;
            this.name = name;
        }
    }

    private static class UIEntityList extends UIList<EntityOption>
    {
        private UIEntityList(Consumer<List<EntityOption>> callback)
        {
            super(callback);
        }

        @Override
        protected String elementToString(UIContext context, int i, EntityOption element)
        {
            return element.name;
        }
    }
}
