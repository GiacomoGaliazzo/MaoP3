#!/usr/bin/env python3
"""Generate the dependency-free, shared Xcode project from the checked-in sources."""
from pathlib import Path
import hashlib
import json
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]


def uid(value):
    return hashlib.sha1(('MaoP3:' + value).encode()).hexdigest()[:24].upper()


def encode(value, depth=0):
    pad = '\t' * depth
    if isinstance(value, dict):
        return '{\n' + ''.join(pad + '\t' + json.dumps(str(k)) + ' = ' + encode(v, depth + 1) + ';\n' for k, v in value.items()) + pad + '}'
    if isinstance(value, list):
        return '(\n' + ''.join(pad + '\t' + encode(v, depth + 1) + ',\n' for v in value) + pad + ')'
    return json.dumps(str(value), ensure_ascii=False)


def main():
    version = json.loads((ROOT / 'version.json').read_text())
    ios = ROOT / 'ios'
    project = ios / 'MaoP3.xcodeproj'
    shared = project / 'xcshareddata/xcschemes'
    shared.mkdir(parents=True, exist_ok=True)
    files = sorted((ios / 'MaoP3').rglob('*.swift'))
    objects = {}
    source_builds, app_children, core_children = [], [], []
    for file in files:
        relative = file.relative_to(ios / 'MaoP3').as_posix()
        reference, build = uid('file:' + relative), uid('build:' + relative)
        objects[reference] = {'isa': 'PBXFileReference', 'lastKnownFileType': 'sourcecode.swift', 'path': file.name, 'sourceTree': '<group>'}
        objects[build] = {'isa': 'PBXBuildFile', 'fileRef': reference}
        source_builds.append(build)
        (core_children if relative.startswith('Core/') else app_children).append(reference)
    resources = []
    for name, kind in [('Assets.xcassets', 'folder.assetcatalog'), ('PrivacyInfo.xcprivacy', 'text.xml')]:
        reference, build = uid('file:' + name), uid('build:' + name)
        objects[reference] = {'isa': 'PBXFileReference', 'lastKnownFileType': kind, 'path': name, 'sourceTree': '<group>'}
        objects[build] = {'isa': 'PBXBuildFile', 'fileRef': reference}
        app_children.append(reference); resources.append(build)
    objects[uid('info')] = {'isa': 'PBXFileReference', 'lastKnownFileType': 'text.plist.xml', 'path': 'Info.plist', 'sourceTree': '<group>'}
    app_children += [uid('info'), uid('core-group')]
    objects[uid('core-group')] = {'isa': 'PBXGroup', 'children': core_children, 'path': 'Core', 'sourceTree': '<group>'}
    objects[uid('app-group')] = {'isa': 'PBXGroup', 'children': app_children, 'path': 'MaoP3', 'sourceTree': '<group>'}
    objects[uid('product')] = {'isa': 'PBXFileReference', 'explicitFileType': 'wrapper.application', 'includeInIndex': 0,
                               'path': 'MaoP3.app', 'sourceTree': 'BUILT_PRODUCTS_DIR'}
    objects[uid('products-group')] = {'isa': 'PBXGroup', 'children': [uid('product')], 'name': 'Products', 'sourceTree': '<group>'}
    objects[uid('main-group')] = {'isa': 'PBXGroup', 'children': [uid('app-group'), uid('products-group')], 'sourceTree': '<group>'}
    objects[uid('sources-phase')] = {'isa': 'PBXSourcesBuildPhase', 'buildActionMask': 2147483647, 'files': source_builds, 'runOnlyForDeploymentPostprocessing': 0}
    objects[uid('resources-phase')] = {'isa': 'PBXResourcesBuildPhase', 'buildActionMask': 2147483647, 'files': resources, 'runOnlyForDeploymentPostprocessing': 0}
    objects[uid('frameworks-phase')] = {'isa': 'PBXFrameworksBuildPhase', 'buildActionMask': 2147483647, 'files': [], 'runOnlyForDeploymentPostprocessing': 0}
    for config in ('Debug', 'Release'):
        common = {'CLANG_ENABLE_MODULES': 'YES', 'IPHONEOS_DEPLOYMENT_TARGET': version['ios_minimum'],
                  'SDKROOT': 'iphoneos', 'SWIFT_VERSION': '5.0', 'SWIFT_STRICT_CONCURRENCY': 'minimal',
                  'GCC_C_LANGUAGE_STANDARD': 'gnu17', 'CLANG_CXX_LANGUAGE_STANDARD': 'gnu++20'}
        objects[uid('project-config:' + config)] = {'isa': 'XCBuildConfiguration', 'name': config, 'buildSettings': common}
        target = {
            'ASSETCATALOG_COMPILER_APPICON_NAME': 'AppIcon', 'CODE_SIGN_STYLE': 'Automatic',
            'CURRENT_PROJECT_VERSION': version['ios_build_number'], 'MARKETING_VERSION': version['version'],
            'GENERATE_INFOPLIST_FILE': 'NO', 'INFOPLIST_FILE': 'MaoP3/Info.plist',
            'PRODUCT_BUNDLE_IDENTIFIER': version['ios_bundle_id'], 'PRODUCT_NAME': '$(TARGET_NAME)',
            'SUPPORTED_PLATFORMS': 'iphoneos iphonesimulator', 'TARGETED_DEVICE_FAMILY': '1,2',
            'SWIFT_VERSION': '5.0', 'SWIFT_STRICT_CONCURRENCY': 'minimal',
            'LD_RUNPATH_SEARCH_PATHS': ['$(inherited)', '@executable_path/Frameworks'],
            'SWIFT_OPTIMIZATION_LEVEL': '-Onone' if config == 'Debug' else '-O',
            'DEBUG_INFORMATION_FORMAT': 'dwarf' if config == 'Debug' else 'dwarf-with-dsym',
            'ENABLE_PREVIEWS': 'YES', 'SWIFT_EMIT_LOC_STRINGS': 'NO'
        }
        objects[uid('target-config:' + config)] = {'isa': 'XCBuildConfiguration', 'name': config, 'buildSettings': target}
    for scope in ('project', 'target'):
        objects[uid(scope + '-config-list')] = {'isa': 'XCConfigurationList', 'buildConfigurations':
            [uid(scope + '-config:Debug'), uid(scope + '-config:Release')], 'defaultConfigurationIsVisible': 0, 'defaultConfigurationName': 'Release'}
    objects[uid('target')] = {
        'isa': 'PBXNativeTarget', 'name': 'MaoP3', 'productName': 'MaoP3', 'productReference': uid('product'),
        'productType': 'com.apple.product-type.application', 'buildConfigurationList': uid('target-config-list'),
        'buildPhases': [uid('sources-phase'), uid('frameworks-phase'), uid('resources-phase')], 'buildRules': [], 'dependencies': []
    }
    objects[uid('project')] = {
        'isa': 'PBXProject', 'attributes': {'BuildIndependentTargetsInParallel': 'YES', 'LastUpgradeCheck': '2600',
             'TargetAttributes': {uid('target'): {'CreatedOnToolsVersion': '26.0', 'ProvisioningStyle': 'Automatic'}}},
        'buildConfigurationList': uid('project-config-list'), 'compatibilityVersion': 'Xcode 14.0',
        'developmentRegion': 'it', 'knownRegions': ['it', 'en', 'Base'], 'hasScannedForEncodings': 0,
        'mainGroup': uid('main-group'), 'productRefGroup': uid('products-group'), 'projectDirPath': '', 'projectRoot': '',
        'targets': [uid('target')]
    }
    data = {'archiveVersion': 1, 'classes': {}, 'objectVersion': 56, 'objects': objects, 'rootObject': uid('project')}
    (project / 'project.pbxproj').write_text('// !$*UTF8*$!\n' + encode(data) + '\n', encoding='utf-8')
    scheme = ET.Element('Scheme', {'LastUpgradeVersion': '2600', 'version': '1.3'})
    build = ET.SubElement(scheme, 'BuildAction', {'parallelizeBuildables': 'YES', 'buildImplicitDependencies': 'YES'})
    entries = ET.SubElement(build, 'BuildActionEntries')
    entry = ET.SubElement(entries, 'BuildActionEntry', {'buildForTesting': 'YES', 'buildForRunning': 'YES', 'buildForProfiling': 'YES', 'buildForArchiving': 'YES', 'buildForAnalyzing': 'YES'})
    def reference(parent):
        ET.SubElement(parent, 'BuildableReference', {'BuildableIdentifier': 'primary', 'BlueprintIdentifier': uid('target'),
            'BuildableName': 'MaoP3.app', 'BlueprintName': 'MaoP3', 'ReferencedContainer': 'container:MaoP3.xcodeproj'})
    reference(entry)
    ET.SubElement(scheme, 'TestAction', {'buildConfiguration': 'Debug', 'selectedDebuggerIdentifier': 'Xcode.DebuggerFoundation.Debugger.LLDB', 'selectedLauncherIdentifier': 'Xcode.IDEFoundation.Launcher.LLDB', 'shouldUseLaunchSchemeArgsEnv': 'YES'})
    launch = ET.SubElement(scheme, 'LaunchAction', {'buildConfiguration': 'Debug', 'selectedDebuggerIdentifier': 'Xcode.DebuggerFoundation.Debugger.LLDB', 'selectedLauncherIdentifier': 'Xcode.IDEFoundation.Launcher.LLDB', 'launchStyle': '0', 'useCustomWorkingDirectory': 'NO', 'ignoresPersistentStateOnLaunch': 'NO', 'debugDocumentVersioning': 'YES', 'allowLocationSimulation': 'YES'})
    reference(ET.SubElement(launch, 'BuildableProductRunnable', {'runnableDebuggingMode': '0'}))
    ET.SubElement(scheme, 'AnalyzeAction', {'buildConfiguration': 'Debug'})
    ET.SubElement(scheme, 'ArchiveAction', {'buildConfiguration': 'Release', 'revealArchiveInOrganizer': 'YES'})
    ET.indent(scheme)
    ET.ElementTree(scheme).write(shared / 'MaoP3.xcscheme', encoding='utf-8', xml_declaration=True)
    print('Generated ios/MaoP3.xcodeproj')


if __name__ == '__main__':
    main()
