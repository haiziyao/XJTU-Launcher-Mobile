from pathlib import Path
Path("build/QA.xcodeproj").mkdir(parents=True, exist_ok=True)
s=Path("Launcher.xcodeproj/project.pbxproj").read_text().replace('path = "', 'path = "../').replace('$(SRCROOT)/','$(SRCROOT)/../').replace('INFOPLIST_FILE = Info.plist','INFOPLIST_FILE = ../Info.plist').replace('cn.xjtu.launcher.ios.preview','cn.xjtu.launcher.ios.localqa')
s=s.replace('SWIFT_VERSION = 6.0;', 'SWIFT_VERSION = 6.0; OTHER_SWIFT_FLAGS = "-DLAUNCHER_UI_TESTS";')
def id(n):return f'AA{n:022d}'
# UI-test-only transport. The production target never links the simulated services.
s=s.replace("children = (", "children = ("+id(10)+",", 1)
s=s.replace("isa = PBXSourcesBuildPhase; buildActionMask = 2147483647; files = (",
            "isa = PBXSourcesBuildPhase; buildActionMask = 2147483647; files = ("+id(11)+",", 1)
s=s.replace("objects = {", "objects = {\n"+id(10)+' = { isa = PBXFileReference; lastKnownFileType = sourcecode.swift; path = "../Tests/UITestSession.swift"; sourceTree = "<group>"; };\n'+
            id(11)+" = { isa = PBXBuildFile; fileRef = "+id(10)+"; };")
s=s.replace('targets = (','targets = ('+id(1)+',').replace('children = (','children = ('+id(2)+',',1)
b='''@1 = {isa = PBXNativeTarget; buildConfigurationList = @3; buildPhases = (@4,); dependencies = (@5,); name = LauncherUITests; productName = LauncherUITests; productReference = @6; productType = "com.apple.product-type.bundle.ui-testing";};
@2 = {isa = PBXFileReference; lastKnownFileType = sourcecode.swift; path = "../Tests/DeviceQA.swift"; sourceTree = "<group>";};
@3 = {isa = XCConfigurationList; buildConfigurations = (@7,@8,); defaultConfigurationName = Release;};
@4 = {isa = PBXSourcesBuildPhase; buildActionMask = 2147483647; files = (@9,); runOnlyForDeploymentPostprocessing = 0;};
@5 = {isa = PBXTargetDependency; target = 000000000000000000000005;};
@6 = {isa = PBXFileReference; explicitFileType = wrapper.cfbundle; path = LauncherUITests.xctest; sourceTree = BUILT_PRODUCTS_DIR;};
@9 = {isa = PBXBuildFile; fileRef = @2;};
'''
for n,c in [(7,'Debug'),(8,'Release')]:
 b+='@%d = {isa = XCBuildConfiguration; buildSettings = {PRODUCT_NAME = LauncherUITests; PRODUCT_BUNDLE_IDENTIFIER = cn.xjtu.launcher.tests; GENERATE_INFOPLIST_FILE = YES; TEST_TARGET_NAME = Launcher; TARGETED_DEVICE_FAMILY = "1,2";}; name = %s;};\n'%(n,c)
if Path('build/room-plugin/index.html').is_file():
 b=b.replace('PRODUCT_NAME = LauncherUITests;', 'PRODUCT_NAME = LauncherUITests; SWIFT_ACTIVE_COMPILATION_CONDITIONS = ROOM_MAP_TEST;')
for i in range(1,10): b=b.replace('@'+str(i),id(i))
Path('build/QA.xcodeproj/project.pbxproj').write_text(s.replace('objects = {','objects = {\n'+b))
