#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
if command -v javac >/dev/null; then
  javac --release 17 -encoding UTF-8 -d "$tmp" app/src/main/java/br/com/ultratv/nativeapp/LibraryCore.java app/src/main/java/br/com/ultratv/nativeapp/BackupCodec.java app/src/main/java/br/com/ultratv/nativeapp/GuideCore.java app/src/main/java/br/com/ultratv/nativeapp/ProfileCore.java app/src/main/java/br/com/ultratv/nativeapp/NativeSyncCodec.java app/src/main/java/br/com/ultratv/nativeapp/AgendaCore.java app/src/main/java/br/com/ultratv/nativeapp/MultiViewCore.java tests/LibraryCoreTest.java tests/BackupCodecTest.java tests/GuideCoreTest.java tests/ProfileCoreTest.java tests/NativeSyncCodecTest.java tests/AgendaCoreTest.java tests/MultiViewCoreTest.java app/src/main/java/br/com/ultratv/nativeapp/LargePlaylistCore.java tests/LargePlaylistCoreTest.java app/src/main/java/br/com/ultratv/nativeapp/SeriesCore.java app/src/main/java/br/com/ultratv/nativeapp/CatalogIndex.java tests/CatalogCoreTest.java app/src/main/java/br/com/ultratv/nativeapp/ArtworkCore.java tests/ArtworkCoreTest.java app/src/main/java/br/com/ultratv/nativeapp/NativeSyncHttp.java app/src/main/java/br/com/ultratv/nativeapp/NativeSyncMerge.java tests/NativeSyncMergeTest.java app/src/main/java/br/com/ultratv/nativeapp/PlaybackPolicy.java tests/PlaybackPolicyTest.java app/src/main/java/br/com/ultratv/nativeapp/RecentCore.java tests/RecentCoreTest.java tests/OfficialBrazilTest.java app/src/main/java/br/com/ultratv/nativeapp/OpenCatalog.java tests/OpenCatalogTest.java app/src/main/java/br/com/ultratv/nativeapp/CatalogPresentation.java tests/CatalogPresentationTest.java app/src/main/java/br/com/ultratv/nativeapp/ChannelGroupCore.java app/src/main/java/br/com/ultratv/nativeapp/OfficialRefreshCore.java tests/ChannelGroupCoreTest.java app/src/main/java/br/com/ultratv/nativeapp/RecoveryCore.java tests/RecoveryCoreTest.java app/src/main/java/br/com/ultratv/nativeapp/LanguagePreferenceCore.java tests/LanguagePreferenceTest.java app/src/main/java/br/com/ultratv/nativeapp/PlayerExperienceCore.java tests/PlayerExperienceTest.java app/src/main/java/br/com/ultratv/nativeapp/OnDemandCore.java tests/OnDemandCoreTest.java
else
  java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -encoding UTF-8 -d "$tmp" app/src/main/java/br/com/ultratv/nativeapp/LibraryCore.java app/src/main/java/br/com/ultratv/nativeapp/BackupCodec.java app/src/main/java/br/com/ultratv/nativeapp/GuideCore.java app/src/main/java/br/com/ultratv/nativeapp/ProfileCore.java app/src/main/java/br/com/ultratv/nativeapp/NativeSyncCodec.java app/src/main/java/br/com/ultratv/nativeapp/AgendaCore.java app/src/main/java/br/com/ultratv/nativeapp/MultiViewCore.java tests/LibraryCoreTest.java tests/BackupCodecTest.java tests/GuideCoreTest.java tests/ProfileCoreTest.java tests/NativeSyncCodecTest.java tests/AgendaCoreTest.java tests/MultiViewCoreTest.java app/src/main/java/br/com/ultratv/nativeapp/LargePlaylistCore.java tests/LargePlaylistCoreTest.java app/src/main/java/br/com/ultratv/nativeapp/SeriesCore.java app/src/main/java/br/com/ultratv/nativeapp/CatalogIndex.java tests/CatalogCoreTest.java app/src/main/java/br/com/ultratv/nativeapp/ArtworkCore.java tests/ArtworkCoreTest.java app/src/main/java/br/com/ultratv/nativeapp/NativeSyncHttp.java app/src/main/java/br/com/ultratv/nativeapp/NativeSyncMerge.java tests/NativeSyncMergeTest.java app/src/main/java/br/com/ultratv/nativeapp/PlaybackPolicy.java tests/PlaybackPolicyTest.java app/src/main/java/br/com/ultratv/nativeapp/RecentCore.java tests/RecentCoreTest.java tests/OfficialBrazilTest.java app/src/main/java/br/com/ultratv/nativeapp/OpenCatalog.java tests/OpenCatalogTest.java app/src/main/java/br/com/ultratv/nativeapp/CatalogPresentation.java tests/CatalogPresentationTest.java app/src/main/java/br/com/ultratv/nativeapp/ChannelGroupCore.java app/src/main/java/br/com/ultratv/nativeapp/OfficialRefreshCore.java tests/ChannelGroupCoreTest.java app/src/main/java/br/com/ultratv/nativeapp/RecoveryCore.java tests/RecoveryCoreTest.java app/src/main/java/br/com/ultratv/nativeapp/LanguagePreferenceCore.java tests/LanguagePreferenceTest.java app/src/main/java/br/com/ultratv/nativeapp/PlayerExperienceCore.java tests/PlayerExperienceTest.java app/src/main/java/br/com/ultratv/nativeapp/OnDemandCore.java tests/OnDemandCoreTest.java
fi
java -cp "$tmp" LibraryCoreTest

java -cp "$tmp" BackupCodecTest

java -cp "$tmp" GuideCoreTest

java -cp "$tmp" ProfileCoreTest

java -cp "$tmp" NativeSyncCodecTest

java -cp "$tmp" AgendaCoreTest

java -cp "$tmp" MultiViewCoreTest

java -Xmx64m -cp "$tmp" LargePlaylistCoreTest

java -Xmx64m -cp "$tmp" CatalogCoreTest

java -Xmx64m -cp "$tmp" ArtworkCoreTest

java -Xmx64m -cp "$tmp" NativeSyncMergeTest

java -Xmx64m -cp "$tmp" PlaybackPolicyTest

java -cp "$tmp" RecentCoreTest
java -cp "$tmp" OfficialBrazilTest

java -cp "$tmp" OpenCatalogTest

java -cp "$tmp" CatalogPresentationTest

java -cp "$tmp" ChannelGroupCoreTest

java -cp "$tmp" RecoveryCoreTest

java -cp "$tmp" LanguagePreferenceTest
java -cp "$tmp" PlayerExperienceTest

java -cp "$tmp" OnDemandCoreTest
