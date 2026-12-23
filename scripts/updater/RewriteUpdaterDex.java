// SPDX-License-Identifier: GPL-3.0-only
import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.*;
import com.android.tools.smali.dexlib2.iface.instruction.*;
import com.android.tools.smali.dexlib2.iface.reference.*;
import com.android.tools.smali.dexlib2.immutable.*;
import com.android.tools.smali.dexlib2.immutable.instruction.*;
import com.android.tools.smali.dexlib2.immutable.reference.*;
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c;
import com.android.tools.smali.dexlib2.writer.pool.DexPool;
import com.android.tools.smali.dexlib2.writer.io.FileDataStore;
import java.io.*;
import java.util.*;

class RewriteUpdaterDex {
    static final String NOTICE = "Lapp/morphe/extension/shared/patches/PatchesUpdateNoticePatch;";
    static final String SETTINGS = "Lapp/morphe/extension/shared/settings/SharedSettings;";
    static final String ENUM = "Lapp/morphe/extension/shared/patches/PatchesUpdateNoticePatch$UpdateNoticeType;";
    static final String UPDATE = "Lapp/youtobepatched/update/StableUpdate;";
    static final String ACTIVITY = "Landroid/app/Activity;";
    static final String ABOUT = "Lapp/morphe/extension/shared/settings/preference/about/MorpheAboutPreference;";
    static final String CLIENT = "Lapp/morphe/extension/shared/settings/preference/about/AboutLinksWebClient;";
    static final String STRING = "Ljava/lang/String;";
    static final List<String> ABOUT_ARGS = List.of("Ljava/util/List;", STRING);
    static final List<String> CLIENT_ARGS = List.of("Landroid/webkit/WebView;", "Landroid/webkit/WebResourceRequest;");
    static boolean matches(Method m, String name, List<String> args, String ret) {
        return m.getName().equals(name) && m.getReturnType().equals(ret)
            && m.getParameterTypes().stream().map(Object::toString).toList().equals(args);
    }
    static Method rename(Method m, String name) {
        return new ImmutableMethod(m.getDefiningClass(), name, m.getParameters(), m.getReturnType(),
            m.getAccessFlags(), m.getAnnotations(), m.getHiddenApiRestrictions(), m.getImplementation());
    }

    static DexBackedDexFile read(String file) throws Exception {
        try (var in = new BufferedInputStream(new FileInputStream(file))) {
            return DexBackedDexFile.fromInputStream(null, in);
        }
    }

    static Method replace(Method m, MethodImplementation body) {
        return new ImmutableMethod(m.getDefiningClass(), m.getName(), m.getParameters(),
                m.getReturnType(), m.getAccessFlags(), m.getAnnotations(), m.getHiddenApiRestrictions(), body);
    }

    static ClassDef replaceClass(ClassDef c, List<Method> methods) {
        return new ImmutableClassDef(c.getType(), c.getAccessFlags(), c.getSuperclass(),
                c.getInterfaces(), c.getSourceFile(), c.getAnnotations(), c.getFields(), methods);
    }

    public static void main(String[] args) throws Exception {
        var dex = read(args[0]);
        boolean hasHook = false, hasSettings = false, hasAbout = false, hasClient = false;
        for (ClassDef c : dex.getClasses()) {
            hasHook |= c.getType().equals(NOTICE);
            hasSettings |= c.getType().equals(SETTINGS);
            hasAbout |= c.getType().equals(ABOUT);
            hasClient |= c.getType().equals(CLIENT);
        }
        if (!hasHook && !hasSettings && !hasAbout && !hasClient) return;
        var pool = new DexPool(dex.getOpcodes());
        int hooks = 0, defaults = 0, about = 0, links = 0;
        for (ClassDef c : dex.getClasses()) {
            if (!c.getType().equals(NOTICE) && !c.getType().equals(SETTINGS) && !c.getType().equals(ABOUT) && !c.getType().equals(CLIENT)) {
                pool.internClass(c); continue;
            }
            List<Method> methods = new ArrayList<>();
            for (Method m : c.getMethods()) {
                if (c.getType().equals(NOTICE) && m.getName().equals("showNoticeIfNeeded")
                        && m.getParameterTypes().size() == 1 && ACTIVITY.contentEquals(m.getParameterTypes().get(0))
                        && m.getReturnType().equals("V") && (m.getAccessFlags() & 8) != 0) {
                    var ref = new ImmutableMethodReference(UPDATE, "check", List.of(ACTIVITY), "V");
                    var body = new ImmutableMethodImplementation(1, List.of(
                        new ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 0, 0, 0, 0, 0, ref),
                        new ImmutableInstruction10x(Opcode.RETURN_VOID)), List.of(), List.of());
                    methods.add(replace(m, body)); hooks++; continue;
                }
                if (c.getType().equals(ABOUT) && matches(m,"createDialogHtml",ABOUT_ARGS,STRING)) {
                    String original = "youtobeOriginalDialogHtml";
                    methods.add(rename(m, original));
                    var orig = new ImmutableMethodReference(ABOUT,original,ABOUT_ARGS,STRING);
                    var augment = new ImmutableMethodReference(UPDATE,"augmentAbout",List.of(STRING,"Landroid/preference/Preference;"),STRING);
                    var version = new ImmutableMethodReference(UPDATE,"aboutVersion",List.of(),STRING);
                    var body = new ImmutableMethodImplementation(4,List.of(
                        new ImmutableInstruction35c(Opcode.INVOKE_STATIC,0,0,0,0,0,0,version),
                        new ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT,3),
                        new ImmutableInstruction35c(Opcode.INVOKE_DIRECT,3,1,2,3,0,0,orig),
                        new ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT,0),
                        new ImmutableInstruction35c(Opcode.INVOKE_STATIC,2,0,1,0,0,0,augment),
                        new ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT,0),
                        new ImmutableInstruction11x(Opcode.RETURN_OBJECT,0)),List.of(),List.of());
                    methods.add(replace(m,body)); about++; continue;
                }
                if (c.getType().equals(CLIENT) && matches(m,"shouldOverrideUrlLoading",CLIENT_ARGS,"Z")) {
                    String original = "youtobeOriginalUrlLoading";
                    methods.add(rename(m, original));
                    var orig = new ImmutableMethodReference(CLIENT,original,CLIENT_ARGS,"Z");
                    var handler = new ImmutableMethodReference(UPDATE,"handleAboutLink",CLIENT_ARGS,"Z");
                    var body = new ImmutableMethodImplementation(4,List.of(
                        new ImmutableInstruction35c(Opcode.INVOKE_STATIC,2,2,3,0,0,0,handler),
                        new ImmutableInstruction11x(Opcode.MOVE_RESULT,0),
                        new ImmutableInstruction21t(Opcode.IF_EQZ,0,3),
                        new ImmutableInstruction11x(Opcode.RETURN,0),
                        new ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL,3,1,2,3,0,0,orig),
                        new ImmutableInstruction11x(Opcode.MOVE_RESULT,0),
                        new ImmutableInstruction11x(Opcode.RETURN,0)),List.of(),List.of());
                    methods.add(replace(m,body)); links++; continue;
                }
                if (c.getType().equals(SETTINGS) && m.getName().equals("<clinit>")) {
                    var body = new MutableMethodImplementation(m.getImplementation());
                    var ins = body.getInstructions();
                    // Locate only the enum default belonging to the update setting key.
                    for (int i = 0; i < ins.size(); i++) {
                        if (!(ins.get(i) instanceof ReferenceInstruction ri)
                                || !(ri.getReference() instanceof StringReference sr)
                                || !sr.getString().equals("morphe_patches_update_notice")) continue;
                        for (int j = Math.max(0, i - 6); j < Math.min(ins.size(), i + 7); j++) {
                            var instruction = ins.get(j);
                            if (instruction.getOpcode() == Opcode.SGET_OBJECT
                                    && instruction instanceof ReferenceInstruction fi
                                    && fi.getReference() instanceof FieldReference f
                                    && f.getDefiningClass().equals(ENUM) && f.getName().equals("OFF")) {
                                int register = ((OneRegisterInstruction) instruction).getRegisterA();
                                body.replaceInstruction(j, new BuilderInstruction21c(Opcode.SGET_OBJECT, register,
                                        new ImmutableFieldReference(ENUM, "STABLE", ENUM)));
                                defaults++;
                            }
                        }
                    }
                    methods.add(replace(m, body)); continue;
                }
                methods.add(m);
            }
            pool.internClass(replaceClass(c, methods));
        }
        if ((hasHook && hooks != 1) || (hasSettings && defaults != 1) || (hasAbout && about != 1) || (hasClient && links != 1))
            throw new IllegalStateException("Unexpected upstream hooks/defaults/about: " + hooks + "/" + defaults + "/" + about);
        if (hasAbout && !hasHook) throw new IllegalStateException("About and update runtime must share an extension");
        if (hasHook) for (ClassDef c : read(args[1]).getClasses()) pool.internClass(c);
        var store = new FileDataStore(new File(args[2]));
        try {
            pool.writeTo(store);
        } finally {
            store.close();
        }
        System.out.println("hooks=" + hooks + " defaults=" + defaults + " about=" + about + " links=" + links);
    }
}
