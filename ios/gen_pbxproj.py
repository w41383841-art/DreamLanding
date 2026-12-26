import hashlib
from pathlib import Path

def uid(seed: str) -> str:
    return hashlib.md5(seed.encode("utf-8")).hexdigest()[:24].upper()

root = Path(__file__).resolve().parent
proj_dir = root / "DreamLanding.xcodeproj"
proj_dir.mkdir(parents=True, exist_ok=True)

app_swift = [
    "DreamLanding/DreamLandingApp.swift",
    "DreamLanding/ContentView.swift",
    "DreamLanding/Models/AppBranding.swift",
    "DreamLanding/Models/DreamAttributes.swift",
    "DreamLanding/Models/DreamModels.swift",
    "DreamLanding/Models/DreamTheme.swift",
    "DreamLanding/Services/DreamAPIClient.swift",
    "DreamLanding/Services/DreamConfigStore.swift",
    "DreamLanding/Services/LiveActivityManager.swift",
    "DreamLanding/Services/PickupCodeParser.swift",
    "DreamLanding/Services/ShiftOCRParser.swift",
    "DreamLanding/Services/SignalCollector.swift",
    "DreamLanding/Views/AnimatedChibiView.swift",
    "DreamLanding/Views/HomeView.swift",
    "DreamLanding/Views/ParcelsView.swift",
    "DreamLanding/Views/PeriodsView.swift",
    "DreamLanding/Views/SettingsView.swift",
    "DreamLanding/Views/ShiftsView.swift",
    "DreamLanding/Views/SmartHomeView.swift",
    "DreamLanding/Views/TodosView.swift",
    "DreamLanding/Views/WeatherView.swift",
]
app_resources = [
    "DreamLanding/Assets.xcassets",
    "DreamLanding/Animations",
]

widget_swift = [
    "DreamLandingWidget/DreamLandingWidget.swift",
    "DreamLanding/Models/AppBranding.swift",
    "DreamLanding/Models/DreamAttributes.swift",
    "DreamLanding/Models/DreamModels.swift",
    "DreamLanding/Models/DreamTheme.swift",
]
widget_resources = [
    "DreamLandingWidget/Assets.xcassets",
]

extra_files = [
    "DreamLanding/Info.plist",
    "DreamLanding/DreamLanding.entitlements",
    "DreamLandingWidget/Info.plist",
    "DreamLandingWidget/DreamLandingWidget.entitlements",
]

# File references
file_refs = {}
def add_fileref(path: str):
    if path in file_refs:
        return file_refs[path]
    fid = uid("FILE:" + path)
    name = Path(path).name
    if path.endswith(".swift"):
        ftype = "sourcecode.swift"
    elif path.endswith(".xcassets"):
        ftype = "folder.assetcatalog"
    elif path.endswith("/Animations"):
        ftype = "folder"
    elif path.endswith(".plist"):
        ftype = "text.plist.xml"
    elif path.endswith(".entitlements"):
        ftype = "text.plist.entitlements"
    else:
        ftype = "text"
    file_refs[path] = (fid, name, ftype)
    return file_refs[path]

for p in app_swift + app_resources + widget_swift + widget_resources + extra_files:
    add_fileref(p)

app_product_ref = uid("PRODUCT:DreamLanding.app")
widget_product_ref = uid("PRODUCT:DreamLandingWidgetExtension.appex")

# Build files
build_files = []
def add_buildfile(tag: str, file_ref_id: str, name: str, settings: str = ""):
    bid = uid("BUILD:" + tag)
    build_files.append((bid, file_ref_id, name, settings))
    return bid

app_src_bids = [add_buildfile("APP_SRC:" + p, file_refs[p][0], file_refs[p][1]) for p in app_swift]
app_res_bids = [add_buildfile("APP_RES:" + p, file_refs[p][0], file_refs[p][1]) for p in app_resources]
widget_src_bids = [add_buildfile("WID_SRC:" + p, file_refs[p][0], file_refs[p][1]) for p in widget_swift]
widget_res_bids = [add_buildfile("WID_RES:" + p, file_refs[p][0], file_refs[p][1]) for p in widget_resources]
embed_widget_bid = add_buildfile(
    "EMBED_WIDGET",
    widget_product_ref,
    "DreamLandingWidgetExtension.appex",
    "settings = {ATTRIBUTES = (RemoveHeadersOnCopy, ); };",
)

# Frameworks for Widget
fw_widgetkit_ref = uid("FW:WidgetKit")
fw_swiftui_ref = uid("FW:SwiftUI")
fw_widgetkit_bid = add_buildfile("WID_FW:WidgetKit", fw_widgetkit_ref, "WidgetKit.framework")
fw_swiftui_bid = add_buildfile("WID_FW:SwiftUI", fw_swiftui_ref, "SwiftUI.framework")

# Groups
grp_root = uid("GRP:ROOT")
grp_app = uid("GRP:DreamLanding")
grp_models = uid("GRP:Models")
grp_services = uid("GRP:Services")
grp_views = uid("GRP:Views")
grp_widget = uid("GRP:DreamLandingWidget")
grp_products = uid("GRP:Products")
grp_frameworks = uid("GRP:Frameworks")

# Targets & Phases
app_target = uid("TARGET:DreamLanding")
widget_target = uid("TARGET:DreamLandingWidgetExtension")

app_sources_phase = uid("PHASE:APP_SRC")
app_fw_phase = uid("PHASE:APP_FW")
app_res_phase = uid("PHASE:APP_RES")
app_embed_phase = uid("PHASE:APP_EMBED")

widget_sources_phase = uid("PHASE:WID_SRC")
widget_fw_phase = uid("PHASE:WID_FW")
widget_res_phase = uid("PHASE:WID_RES")

widget_dep = uid("DEP:WIDGET")
widget_proxy = uid("PROXY:WIDGET")

proj_id = uid("PROJECT:DreamLanding")
proj_cfg_list = uid("CFGLIST:PROJ")
proj_dbg = uid("CFG:PROJ_DBG")
proj_rel = uid("CFG:PROJ_REL")

app_cfg_list = uid("CFGLIST:APP")
app_dbg = uid("CFG:APP_DBG")
app_rel = uid("CFG:APP_REL")

wid_cfg_list = uid("CFGLIST:WID")
wid_dbg = uid("CFG:WID_DBG")
wid_rel = uid("CFG:WID_REL")

lines = []
w = lines.append

w("// !$*UTF8*$!")
w("{")
w("\tarchiveVersion = 1;")
w("\tclasses = {")
w("\t};")
w("\tobjectVersion = 56;")
w("\tobjects = {")
w("")
w("/* Begin PBXBuildFile section */")
for bid, fref, name, settings in build_files:
    s = f" {settings}" if settings else ""
    w(f"\t\t{bid} /* {name} */ = {{isa = PBXBuildFile; fileRef = {fref} /* {name} */;{s} }};")
w("/* End PBXBuildFile section */")
w("")
w("/* Begin PBXContainerItemProxy section */")
w(f"\t\t{widget_proxy} /* PBXContainerItemProxy */ = {{")
w("\t\t\tisa = PBXContainerItemProxy;")
w(f"\t\t\tcontainerPortal = {proj_id} /* Project object */;")
w("\t\t\tproxyType = 1;")
w(f"\t\t\tremoteGlobalIDString = {widget_target};")
w("\t\t\tremoteInfo = DreamLandingWidgetExtension;")
w("\t\t};")
w("/* End PBXContainerItemProxy section */")
w("")
w("/* Begin PBXCopyFilesBuildPhase section */")
w(f"\t\t{app_embed_phase} /* Embed Foundation Extensions */ = {{")
w("\t\t\tisa = PBXCopyFilesBuildPhase;")
w("\t\t\tbuildActionMask = 2147483647;")
w("\t\t\tdstPath = \"\";")
w("\t\t\tdstSubfolderSpec = 13;")
w("\t\t\tfiles = (")
w(f"\t\t\t\t{embed_widget_bid} /* DreamLandingWidgetExtension.appex in Embed Foundation Extensions */,")
w("\t\t\t);")
w("\t\t\tname = \"Embed Foundation Extensions\";")
w("\t\t\trunOnlyForDeploymentPostprocessing = 0;")
w("\t\t};")
w("/* End PBXCopyFilesBuildPhase section */")
w("")
w("/* Begin PBXFileReference section */")
w(f"\t\t{app_product_ref} /* DreamLanding.app */ = {{isa = PBXFileReference; explicitFileType = wrapper.application; includeInIndex = 0; path = DreamLanding.app; sourceTree = BUILT_PRODUCTS_DIR; }};")
w(f"\t\t{widget_product_ref} /* DreamLandingWidgetExtension.appex */ = {{isa = PBXFileReference; explicitFileType = \"wrapper.app-extension\"; includeInIndex = 0; path = DreamLandingWidgetExtension.appex; sourceTree = BUILT_PRODUCTS_DIR; }};")
w(f"\t\t{fw_widgetkit_ref} /* WidgetKit.framework */ = {{isa = PBXFileReference; lastKnownFileType = wrapper.framework; name = WidgetKit.framework; path = System/Library/Frameworks/WidgetKit.framework; sourceTree = SDKROOT; }};")
w(f"\t\t{fw_swiftui_ref} /* SwiftUI.framework */ = {{isa = PBXFileReference; lastKnownFileType = wrapper.framework; name = SwiftUI.framework; path = System/Library/Frameworks/SwiftUI.framework; sourceTree = SDKROOT; }};")
for path, (fid, name, ftype) in sorted(file_refs.items()):
    w(f"\t\t{fid} /* {name} */ = {{isa = PBXFileReference; lastKnownFileType = {ftype}; name = {name}; path = {path}; sourceTree = \"<group>\"; }};")
w("/* End PBXFileReference section */")
w("")
w("/* Begin PBXFrameworksBuildPhase section */")
w(f"\t\t{app_fw_phase} /* Frameworks */ = {{")
w("\t\t\tisa = PBXFrameworksBuildPhase;")
w("\t\t\tbuildActionMask = 2147483647;")
w("\t\t\tfiles = (")
w("\t\t\t);")
w("\t\t\trunOnlyForDeploymentPostprocessing = 0;")
w("\t\t};")
w(f"\t\t{widget_fw_phase} /* Frameworks */ = {{")
w("\t\t\tisa = PBXFrameworksBuildPhase;")
w("\t\t\tbuildActionMask = 2147483647;")
w("\t\t\tfiles = (")
w(f"\t\t\t\t{fw_swiftui_bid} /* SwiftUI.framework in Frameworks */,")
w(f"\t\t\t\t{fw_widgetkit_bid} /* WidgetKit.framework in Frameworks */,")
w("\t\t\t);")
w("\t\t\trunOnlyForDeploymentPostprocessing = 0;")
w("\t\t};")
w("/* End PBXFrameworksBuildPhase section */")
w("")
w("/* Begin PBXGroup section */")
w(f"\t\t{grp_root} = {{")
w("\t\t\tisa = PBXGroup;")
w("\t\t\tchildren = (")
w(f"\t\t\t\t{grp_app} /* DreamLanding */,")
w(f"\t\t\t\t{grp_widget} /* DreamLandingWidget */,")
w(f"\t\t\t\t{grp_frameworks} /* Frameworks */,")
w(f"\t\t\t\t{grp_products} /* Products */,")
w("\t\t\t);")
w("\t\t\tsourceTree = \"<group>\";")
w("\t\t};")

def emit_group(gid, name, children_ids):
    w(f"\t\t{gid} /* {name} */ = {{")
    w("\t\t\tisa = PBXGroup;")
    w("\t\t\tchildren = (")
    for cid, cname in children_ids:
        w(f"\t\t\t\t{cid} /* {cname} */,")
    w("\t\t\t);")
    w(f"\t\t\tname = {name};")
    w("\t\t\tsourceTree = \"<group>\";")
    w("\t\t};")

emit_group(grp_products, "Products", [
    (app_product_ref, "DreamLanding.app"),
    (widget_product_ref, "DreamLandingWidgetExtension.appex"),
])
emit_group(grp_frameworks, "Frameworks", [
    (fw_widgetkit_ref, "WidgetKit.framework"),
    (fw_swiftui_ref, "SwiftUI.framework"),
])
emit_group(grp_models, "Models", [
    (file_refs["DreamLanding/Models/DreamAttributes.swift"][0], "DreamAttributes.swift"),
    (file_refs["DreamLanding/Models/DreamModels.swift"][0], "DreamModels.swift"),
    (file_refs["DreamLanding/Models/DreamTheme.swift"][0], "DreamTheme.swift"),
])
emit_group(grp_services, "Services", [
    (file_refs["DreamLanding/Services/DreamAPIClient.swift"][0], "DreamAPIClient.swift"),
    (file_refs["DreamLanding/Services/DreamConfigStore.swift"][0], "DreamConfigStore.swift"),
    (file_refs["DreamLanding/Services/LiveActivityManager.swift"][0], "LiveActivityManager.swift"),
    (file_refs["DreamLanding/Services/PickupCodeParser.swift"][0], "PickupCodeParser.swift"),
    (file_refs["DreamLanding/Services/ShiftOCRParser.swift"][0], "ShiftOCRParser.swift"),
    (file_refs["DreamLanding/Services/SignalCollector.swift"][0], "SignalCollector.swift"),
])
emit_group(grp_views, "Views", [
    (file_refs["DreamLanding/Views/AnimatedChibiView.swift"][0], "AnimatedChibiView.swift"),
    (file_refs["DreamLanding/Views/HomeView.swift"][0], "HomeView.swift"),
    (file_refs["DreamLanding/Views/ParcelsView.swift"][0], "ParcelsView.swift"),
    (file_refs["DreamLanding/Views/SettingsView.swift"][0], "SettingsView.swift"),
    (file_refs["DreamLanding/Views/PeriodsView.swift"][0], "PeriodsView.swift"),
    (file_refs["DreamLanding/Views/ShiftsView.swift"][0], "ShiftsView.swift"),
    (file_refs["DreamLanding/Views/SmartHomeView.swift"][0], "SmartHomeView.swift"),
    (file_refs["DreamLanding/Views/TodosView.swift"][0], "TodosView.swift"),
])
emit_group(grp_app, "DreamLanding", [
    (file_refs["DreamLanding/DreamLandingApp.swift"][0], "DreamLandingApp.swift"),
    (file_refs["DreamLanding/ContentView.swift"][0], "ContentView.swift"),
    (grp_models, "Models"),
    (grp_services, "Services"),
    (grp_views, "Views"),
    (file_refs["DreamLanding/Assets.xcassets"][0], "Assets.xcassets"),
    (file_refs["DreamLanding/Animations"][0], "Animations"),
    (file_refs["DreamLanding/Info.plist"][0], "Info.plist"),
    (file_refs["DreamLanding/DreamLanding.entitlements"][0], "DreamLanding.entitlements"),
])
emit_group(grp_widget, "DreamLandingWidget", [
    (file_refs["DreamLandingWidget/DreamLandingWidget.swift"][0], "DreamLandingWidget.swift"),
    (file_refs["DreamLandingWidget/Assets.xcassets"][0], "Assets.xcassets"),
    (file_refs["DreamLandingWidget/Info.plist"][0], "Info.plist"),
    (file_refs["DreamLandingWidget/DreamLandingWidget.entitlements"][0], "DreamLandingWidget.entitlements"),
])
w("/* End PBXGroup section */")
w("")
w("/* Begin PBXNativeTarget section */")
w(f"\t\t{app_target} /* DreamLanding */ = {{")
w("\t\t\tisa = PBXNativeTarget;")
w(f"\t\t\tbuildConfigurationList = {app_cfg_list} /* Build configuration list for PBXNativeTarget \"DreamLanding\" */;")
w("\t\t\tbuildPhases = (")
w(f"\t\t\t\t{app_sources_phase} /* Sources */,")
w(f"\t\t\t\t{app_fw_phase} /* Frameworks */,")
w(f"\t\t\t\t{app_res_phase} /* Resources */,")
w(f"\t\t\t\t{app_embed_phase} /* Embed Foundation Extensions */,")
w("\t\t\t);")
w("\t\t\tbuildRules = (")
w("\t\t\t);")
w("\t\t\tdependencies = (")
w(f"\t\t\t\t{widget_dep} /* PBXTargetDependency */,")
w("\t\t\t);")
w("\t\t\tname = DreamLanding;")
w("\t\t\tproductName = DreamLanding;")
w(f"\t\t\tproductReference = {app_product_ref} /* DreamLanding.app */;")
w("\t\t\tproductType = \"com.apple.product-type.application\";")
w("\t\t};")

w(f"\t\t{widget_target} /* DreamLandingWidgetExtension */ = {{")
w("\t\t\tisa = PBXNativeTarget;")
w(f"\t\t\tbuildConfigurationList = {wid_cfg_list} /* Build configuration list for PBXNativeTarget \"DreamLandingWidgetExtension\" */;")
w("\t\t\tbuildPhases = (")
w(f"\t\t\t\t{widget_sources_phase} /* Sources */,")
w(f"\t\t\t\t{widget_fw_phase} /* Frameworks */,")
w(f"\t\t\t\t{widget_res_phase} /* Resources */,")
w("\t\t\t);")
w("\t\t\tbuildRules = (")
w("\t\t\t);")
w("\t\t\tdependencies = (")
w("\t\t\t);")
w("\t\t\tname = DreamLandingWidgetExtension;")
w("\t\t\tproductName = DreamLandingWidgetExtension;")
w(f"\t\t\tproductReference = {widget_product_ref} /* DreamLandingWidgetExtension.appex */;")
w("\t\t\tproductType = \"com.apple.product-type.app-extension\";")
w("\t\t};")
w("/* End PBXNativeTarget section */")
w("")
w("/* Begin PBXProject section */")
w(f"\t\t{proj_id} /* Project object */ = {{")
w("\t\t\tisa = PBXProject;")
w("\t\t\tattributes = {")
w("\t\t\t\tBuildIndependentTargetsInParallel = 1;")
w("\t\t\t\tLastSwiftUpdateCheck = 1600;")
w("\t\t\t\tLastUpgradeCheck = 1600;")
w("\t\t\t\tTargetAttributes = {")
w(f"\t\t\t\t\t{app_target} = {{")
w("\t\t\t\t\t\tCreatedOnToolsVersion = 16.0;")
w("\t\t\t\t\t};")
w(f"\t\t\t\t\t{widget_target} = {{")
w("\t\t\t\t\t\tCreatedOnToolsVersion = 16.0;")
w("\t\t\t\t\t};")
w("\t\t\t\t};")
w("\t\t\t};")
w(f"\t\t\tbuildConfigurationList = {proj_cfg_list} /* Build configuration list for PBXProject \"DreamLanding\" */;")
w("\t\t\tcompatibilityVersion = \"Xcode 14.0\";")
w("\t\t\tdevelopmentRegion = \"zh-Hans\";")
w("\t\t\thasScannedForEncodings = 0;")
w("\t\t\tknownRegions = (")
w("\t\t\t\ten,")
w("\t\t\t\tBase,")
w("\t\t\t\t\"zh-Hans\",")
w("\t\t\t);")
w(f"\t\t\tmainGroup = {grp_root};")
w(f"\t\t\tproductRefGroup = {grp_products} /* Products */;")
w("\t\t\tprojectDirPath = \"\";")
w("\t\t\tprojectRoot = \"\";")
w("\t\t\ttargets = (")
w(f"\t\t\t\t{app_target} /* DreamLanding */,")
w(f"\t\t\t\t{widget_target} /* DreamLandingWidgetExtension */,")
w("\t\t\t);")
w("\t\t};")
w("/* End PBXProject section */")
w("")
w("/* Begin PBXResourcesBuildPhase section */")
w(f"\t\t{app_res_phase} /* Resources */ = {{")
w("\t\t\tisa = PBXResourcesBuildPhase;")
w("\t\t\tbuildActionMask = 2147483647;")
w("\t\t\tfiles = (")
for bid in app_res_bids:
    w(f"\t\t\t\t{bid},")
w("\t\t\t);")
w("\t\t\trunOnlyForDeploymentPostprocessing = 0;")
w("\t\t};")
w(f"\t\t{widget_res_phase} /* Resources */ = {{")
w("\t\t\tisa = PBXResourcesBuildPhase;")
w("\t\t\tbuildActionMask = 2147483647;")
w("\t\t\tfiles = (")
for bid in widget_res_bids:
    w(f"\t\t\t\t{bid},")
w("\t\t\t);")
w("\t\t\trunOnlyForDeploymentPostprocessing = 0;")
w("\t\t};")
w("/* End PBXResourcesBuildPhase section */")
w("")
w("/* Begin PBXSourcesBuildPhase section */")
w(f"\t\t{app_sources_phase} /* Sources */ = {{")
w("\t\t\tisa = PBXSourcesBuildPhase;")
w("\t\t\tbuildActionMask = 2147483647;")
w("\t\t\tfiles = (")
for bid in app_src_bids:
    w(f"\t\t\t\t{bid},")
w("\t\t\t);")
w("\t\t\trunOnlyForDeploymentPostprocessing = 0;")
w("\t\t};")
w(f"\t\t{widget_sources_phase} /* Sources */ = {{")
w("\t\t\tisa = PBXSourcesBuildPhase;")
w("\t\t\tbuildActionMask = 2147483647;")
w("\t\t\tfiles = (")
for bid in widget_src_bids:
    w(f"\t\t\t\t{bid},")
w("\t\t\t);")
w("\t\t\trunOnlyForDeploymentPostprocessing = 0;")
w("\t\t};")
w("/* End PBXSourcesBuildPhase section */")
w("")
w("/* Begin PBXTargetDependency section */")
w(f"\t\t{widget_dep} /* PBXTargetDependency */ = {{")
w("\t\t\tisa = PBXTargetDependency;")
w(f"\t\t\ttarget = {widget_target} /* DreamLandingWidgetExtension */;")
w(f"\t\t\ttargetProxy = {widget_proxy} /* PBXContainerItemProxy */;")
w("\t\t};")
w("/* End PBXTargetDependency section */")
w("")
w("/* Begin XCBuildConfiguration section */")
for cid, name, is_debug in [(proj_dbg, "Debug", True), (proj_rel, "Release", False)]:
    w(f"\t\t{cid} /* {name} */ = {{")
    w("\t\t\tisa = XCBuildConfiguration;")
    w("\t\t\tbuildSettings = {")
    w("\t\t\t\tALWAYS_SEARCH_USER_PATHS = NO;")
    w("\t\t\t\tCLANG_ENABLE_MODULES = YES;")
    w("\t\t\t\tCLANG_ENABLE_OBJC_ARC = YES;")
    w("\t\t\t\tIPHONEOS_DEPLOYMENT_TARGET = 17.0;")
    w("\t\t\t\tSDKROOT = iphoneos;")
    w("\t\t\t\tSWIFT_VERSION = 5.0;")
    if is_debug:
        w("\t\t\t\tONLY_ACTIVE_ARCH = YES;")
        w("\t\t\t\tSWIFT_OPTIMIZATION_LEVEL = \"-Onone\";")
        w("\t\t\t\tENABLE_TESTABILITY = YES;")
    else:
        w("\t\t\t\tSWIFT_OPTIMIZATION_LEVEL = \"-O\";")
    w("\t\t\t};")
    w(f"\t\t\tname = {name};")
    w("\t\t};")

for cid, name in [(app_dbg, "Debug"), (app_rel, "Release")]:
    w(f"\t\t{cid} /* {name} */ = {{")
    w("\t\t\tisa = XCBuildConfiguration;")
    w("\t\t\tbuildSettings = {")
    w("\t\t\t\tASSETCATALOG_COMPILER_APPICON_NAME = AppIcon;")
    w("\t\t\t\tASSETCATALOG_COMPILER_GLOBAL_ACCENT_COLOR_NAME = AccentColor;")
    w("\t\t\t\tCODE_SIGN_ENTITLEMENTS = DreamLanding/DreamLanding.entitlements;")
    w("\t\t\t\tCODE_SIGN_STYLE = Automatic;")
    w("\t\t\t\tCURRENT_PROJECT_VERSION = 1;")
    w("\t\t\t\tDEVELOPMENT_TEAM = YOUR_TEAM_ID;")
    w("\t\t\t\tGENERATE_INFOPLIST_FILE = NO;")
    w("\t\t\t\tINFOPLIST_FILE = DreamLanding/Info.plist;")
    w("\t\t\t\tIPHONEOS_DEPLOYMENT_TARGET = 17.0;")
    w("\t\t\t\tLD_RUNPATH_SEARCH_PATHS = (\"$(inherited)\", \"@executable_path/Frameworks\");")
    w("\t\t\t\tMARKETING_VERSION = 1.0;")
    w("\t\t\t\tPRODUCT_BUNDLE_IDENTIFIER = com.example.dreamlanding;")
    w("\t\t\t\tPRODUCT_NAME = \"$(TARGET_NAME)\";")
    w("\t\t\t\tSUPPORTED_PLATFORMS = \"iphoneos iphonesimulator\";")
    w("\t\t\t\tSUPPORTS_MACCATALYST = NO;")
    w("\t\t\t\tSWIFT_EMIT_LOC_STRINGS = YES;")
    w("\t\t\t\tTARGETED_DEVICE_FAMILY = \"1\";")
    w("\t\t\t};")
    w(f"\t\t\tname = {name};")
    w("\t\t};")

for cid, name in [(wid_dbg, "Debug"), (wid_rel, "Release")]:
    w(f"\t\t{cid} /* {name} */ = {{")
    w("\t\t\tisa = XCBuildConfiguration;")
    w("\t\t\tbuildSettings = {")
    w("\t\t\t\tCODE_SIGN_ENTITLEMENTS = DreamLandingWidget/DreamLandingWidget.entitlements;")
    w("\t\t\t\tCODE_SIGN_STYLE = Automatic;")
    w("\t\t\t\tCURRENT_PROJECT_VERSION = 1;")
    w("\t\t\t\tDEVELOPMENT_TEAM = YOUR_TEAM_ID;")
    w("\t\t\t\tGENERATE_INFOPLIST_FILE = NO;")
    w("\t\t\t\tINFOPLIST_FILE = DreamLandingWidget/Info.plist;")
    w("\t\t\t\tIPHONEOS_DEPLOYMENT_TARGET = 17.0;")
    w("\t\t\t\tLD_RUNPATH_SEARCH_PATHS = (\"$(inherited)\", \"@executable_path/Frameworks\", \"@executable_path/../../Frameworks\");")
    w("\t\t\t\tMARKETING_VERSION = 1.0;")
    w("\t\t\t\tPRODUCT_BUNDLE_IDENTIFIER = com.example.dreamlanding.widget;")
    w("\t\t\t\tPRODUCT_NAME = \"$(TARGET_NAME)\";")
    w("\t\t\t\tSKIP_INSTALL = YES;")
    w("\t\t\t\tSUPPORTED_PLATFORMS = \"iphoneos iphonesimulator\";")
    w("\t\t\t\tSUPPORTS_MACCATALYST = NO;")
    w("\t\t\t\tSWIFT_EMIT_LOC_STRINGS = YES;")
    w("\t\t\t\tTARGETED_DEVICE_FAMILY = \"1\";")
    w("\t\t\t};")
    w(f"\t\t\tname = {name};")
    w("\t\t};")
w("/* End XCBuildConfiguration section */")
w("")
w("/* Begin XCConfigurationList section */")
for lid, desc, dbg, rel in [
    (proj_cfg_list, 'Build configuration list for PBXProject "DreamLanding"', proj_dbg, proj_rel),
    (app_cfg_list, 'Build configuration list for PBXNativeTarget "DreamLanding"', app_dbg, app_rel),
    (wid_cfg_list, 'Build configuration list for PBXNativeTarget "DreamLandingWidgetExtension"', wid_dbg, wid_rel),
]:
    w(f"\t\t{lid} /* {desc} */ = {{")
    w("\t\t\tisa = XCConfigurationList;")
    w("\t\t\tbuildConfigurations = (")
    w(f"\t\t\t\t{dbg} /* Debug */,")
    w(f"\t\t\t\t{rel} /* Release */,")
    w("\t\t\t);")
    w("\t\t\tdefaultConfigurationIsVisible = 0;")
    w("\t\t\tdefaultConfigurationName = Release;")
    w("\t\t};")
w("/* End XCConfigurationList section */")
w("\t};")
w(f"\trootObject = {proj_id} /* Project object */;")
w("}")

(proj_dir / "project.pbxproj").write_text("\n".join(lines) + "\n", encoding="utf-8")
print("Generated", proj_dir / "project.pbxproj")
