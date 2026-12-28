package net.pistonmaster.cubeconverter.demo;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.animation.ActorPlayback;
import net.pistonmaster.cubeconverter.animation.AnimationClip;
import net.pistonmaster.cubeconverter.animation.AnimationController;
import net.pistonmaster.cubeconverter.animation.AnimationEvents;
import net.pistonmaster.cubeconverter.animation.AnimationGraph;
import net.pistonmaster.cubeconverter.animation.ControllerPlayback;
import net.pistonmaster.cubeconverter.animation.Expression;
import net.pistonmaster.cubeconverter.animation.Molang;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;
import net.pistonmaster.cubeconverter.data.bedrock.controller.BedrockRenderController;
import net.pistonmaster.cubeconverter.parser.bedrock.controller.BedrockControllerParser;
import net.pistonmaster.cubeconverter.parser.bedrock.data.BedrockDataParser;
import net.pistonmaster.cubeconverter.resource.BedrockNames;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;

/** Each reference owns its own clock, even when two states refer to the same animation. */
final class Actor extends AnimationGraph<AnimationController, AnimationClip, RuntimeException> {
    record Resources(Map<String, Supplier<AnimationController>> controllers, Map<String, Supplier<AnimationClip>> clips,
                     Map<String, Supplier<Boolean>> deferred, List<BedrockRenderController> render, List<JsonObject> materials) {
        // Decode only referenced definitions. Packs can contain unrelated unsupported animations.
        private static <T> JsonDecoder<Map<String, Supplier<T>>> definitions(JsonDecoder<T> decoder) {
            JsonDecoder<Supplier<T>> lazy = in -> () -> decoder.decode(in);
            return lazy.members().map(BedrockNames::dictionary);
        }

        private static final JsonDecoder<Resources> DECODER = JsonDecoder.object(in -> new Resources(
                in.get("controllers", definitions(AnimationController.decoder(
                        new AnimationController.Limits(256, 256, 1024, Float.POSITIVE_INFINITY))), Map.of()),
                in.get("clips", definitions(AnimationClip.decoder(
                        new AnimationClip.Limits(1024, 4096, 1024, 3600))), Map.of()),
                in.get("versions", definitions(JsonCodecs.TEXT.map(ActorPlayback::deferredEntry)), Map.of()),
                BedrockControllerParser.DECODER.decode(in), in.list("materials", value -> value.object())));
    }

    private final Viewer viewer;
    private final Resources resources;
    private final BedrockActorData.Scripts scripts;
    private final List<Child> roots = new ArrayList<>();
    private final Molang.Numbers<RuntimeException> engine;
    private final Set<String> missing = new LinkedHashSet<>();
    private final List<String> states = new ArrayList<>();
    private boolean started;
    private int budget;
    private Layer queryState;
    private float frameDelta;
    private float animationTime;

    static Map<String, BedrockRenderController> renderControllers() {
        return new TreeMap<>(Comparator.comparing(BedrockNames::lowercase));
    }

    static Actor read(Viewer viewer, JsonObject resources) {
        JsonObject doc = resources.getAsJsonObject("actor");
        BedrockActorData data = BedrockDataParser.parseEntity(doc);
        if (data == null) data = BedrockDataParser.parseAttachable(doc);
        return new Actor(viewer, Resources.DECODER.decode(resources), data);
    }

    boolean started() { return started; }

    private Actor(Viewer viewer, Resources resources, BedrockActorData data) {
        super(data.resources().animations());
        this.viewer = viewer;
        this.resources = resources;
        engine = viewer::number;
        scripts = data.scripts();
        viewer.surfaces(data, resources);
        for (var controller : data.animationControllers()) add(controller.identifier(), true, "");
        for (var ref : scripts.animates()) add(ref.name(), false, ref.expression());
    }

    private void add(String reference, boolean direct, String weight) {
        if (resolve(reference, direct)) {
            roots.add(new Child(name(reference, direct),
                    weight.isEmpty() ? new Expression.Constant(1) : new Expression.Script(weight)));
        } else missing.add(reference);
    }

    @Override protected boolean isController(String name) {
        return resources.controllers.containsKey(name);
    }

    @Override protected AnimationController controller(String name) {
        if (!isController(name)) {
            missing.add(name);
            return null;
        }
        return resources.controllers.get(name).get();
    }

    @Override protected AnimationClip clip(String name) {
        var body = resources.clips.get(name);
        if (body == null) {
            missing.add(name);
            return null;
        }
        return body.get();
    }

    @Override protected Iterable<String> references(AnimationController controller) {
        var names = new ArrayList<String>();
        for (var state : controller.states().values()) {
            for (var ref : state.animations()) names.add(ref.name());
        }
        return names;
    }

    String status() {
        return String.join(" · ", states) + (missing.isEmpty() ? "" : " Missing: " + String.join(", ", missing));
    }

    void reset() {
        started = false;
        animationTime = 0;
        roots.forEach(Child::reset);
    }

    void advance(float delta, Viewer.Pose pose) {
        playback(() -> prepare(delta, pose));
        Runnable animate = () -> {
            for (var root : roots) root.play(1, pose);
        };
        pose.animate(() -> playback(animate));
    }

    // Render expressions run around the animation callback. Only playback failures reset the clocks.
    private void playback(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException failure) {
            reset();
            throw failure;
        }
    }

    private void prepare(float delta, Viewer.Pose pose) {
        frameDelta = delta;
        budget = 2048;
        states.clear();
        viewer.query("anim_time", animationTime);
        if (!started) {
            bind(null);
            viewer.runScript(scripts.initialize());
        }
        started = true;
        viewer.setupEquipment();
        viewer.runScript(scripts.preAnimation());
        // Scale expressions share actor variables. Bedrock visits the axes in Z, Y, X order.
        var scale = scripts.scale();
        float uniform = engine.evaluate(scale.scale());
        float z = engine.evaluate(scale.scaleZ());
        float y = engine.evaluate(scale.scaleY());
        float x = engine.evaluate(scale.scaleX());
        pose.scale(uniform, x, y, z);
    }

    private void bind(Layer layer) {
        queryState = layer;
        viewer.query("state_time", layer == null ? 0 : layer.time());
        viewer.query("any_animation_finished", layer != null && layer.children.stream().anyMatch(c -> c.finished) ? 1 : 0);
        viewer.query("all_animations_finished", layer != null && layer.complete() ? 1 : 0);
    }

    private final class Child {
        final Expression expression;
        final ClipPlayer clip;
        final Player player;
        boolean finished;

        Child(String id, Expression expression) {
            this.expression = expression;
            var animation = resolvedClip(id);
            clip = animation == null ? null : new ClipPlayer(viewer, animation);
            player = resolvedController(id) == null ? null : new Player(id, expression);
        }

        void reset() {
            finished = false;
            if (clip != null) clip.reset();
            if (player != null) player.reset();
        }

        void restart() {
            finished = false;
            if (clip != null) clip.reset();
            if (player != null) player.restart();
        }

        void play(float inherited, Viewer.Pose pose) {
            if (--budget < 0) throw new IllegalArgumentException("Too many active animation references");
            float weight = inherited * engine.value(expression);
            if (weight < Math.ulp(1F)) return;
            if (player != null) {
                try {
                    player.advance(player.definition.initial(), player.deferred, frameDelta, weight, true, pose);
                    finished = player.current().complete();
                } finally {
                    bind(null);
                }
                states.add(player.id.substring(player.id.lastIndexOf('.') + 1) + " / " + player.current().name);
            } else if (clip != null) {
                animationTime = clip.play(frameDelta, weight, pose);
                finished = clip.finished;
            }
        }
    }

    private final class Player extends ActorPlayback<Layer, Viewer.Pose> {
        final String id;
        final AnimationController definition;
        final boolean deferred;
        final Expression weight;

        Player(String id, Expression weight) {
            this.weight = weight;
            this.id = id;
            definition = resolvedController(id);
            var version = resources.deferred.get(id);
            deferred = version != null && version.get();
        }

        @Override protected float referenceWeight() { return engine.value(weight); }
        @Override protected Layer createState(String name) { return new Layer(name, definition.states().get(name)); }
        @Override protected Viewer.Pose emptyPose() { return viewer.new Pose(); }
        @Override protected void blend(Viewer.Pose out, Viewer.Pose before, Viewer.Pose after, float progress) {
            out.blend(before, after, progress);
        }
        @Override protected void bindQueries(Layer layer) {
            bind(layer);
        }
    }

    private final class Layer extends ActorPlayback.State<Viewer.Pose> {
        final String name;
        final AnimationController.State state;
        final List<Child> children = new ArrayList<>();

        final AnimationEvents events;

        Layer(String name, AnimationController.State state) {
            events = state.events();
            this.name = name;
            this.state = state;
            for (var ref : state.animations()) {
                var child = new Child(Actor.this.name(ref.name(), false), ref.weight());
                if (child.clip != null || child.player != null) children.add(child);
            }
        }

        boolean complete() { return children.stream().allMatch(c -> c.finished); }

        @Override protected void restartChildren() {
            children.forEach(Child::restart);
        }

        @Override protected String transition() {
            // The outgoing state remains bound through both exit and entry scripts.
            viewer.query("state_time", time());
            for (var edge : state.transitions()) if (engine.value(edge.condition()) != 0) return edge.target();
            return null;
        }

        @Override protected void enter() { viewer.runScript(state.entry()); }
        @Override protected void exit() { viewer.runScript(state.exit()); }
        @Override protected void effects() { viewer.events(events, -1, 0); }
        @Override protected float blendDuration() { return state.blend(); }
        @Override protected float outgoingWeight(float elapsed) { return state.outgoingWeight(elapsed); }
        @Override protected boolean shortestPath() { return state.shortestPath(); }

        @Override protected void sample(float weight, Viewer.Pose pose) {
            if (weight < Math.ulp(1F)) return;
            viewer.query("state_time", queryState == null ? 0 : queryState.time());
            ControllerPlayback.applyVariables(state, engine, viewer::variable);
            // A weight can read the clock or variable writes of the preceding clip.
            for (var child : children) child.play(weight, pose);
        }
    }
}
