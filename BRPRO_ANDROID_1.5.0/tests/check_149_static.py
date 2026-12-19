from pathlib import Path
import xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
k=root/'player/src/main/java/com/viraplay/player'
read=lambda name:(k/name).read_text()
common,player,picker,app,tv=(read(n) for n in ('CommonComponents.kt','PlayerScreen.kt','LiveChannelPicker.kt','BrProApp.kt','TvScreens.kt'))
build=(root/'player/build.gradle.kts').read_text()
gates={
 'identidade/versionamento': 'applicationId = "com.brpro.android"' in build and 'minSdk = 24' in build and '?: 21, 21)' in build and '?: "1.5.1"' in build,
 'formula de assinatura existente': all(x in build for x in ('BRPRO_KEYSTORE_PATH','BRPRO_STORE_PASSWORD','BRPRO_KEY_ALIAS','BRPRO_KEY_PASSWORD')),
 'favoritos: clique/pressão longa': 'combinedClickable(onClick = onClick, onLongClick = toggle' in common and 'clickable(enabled = toggle != null && favoriteFocusable)' in common and 'clickable(enabled = favoriteFocusable, onClick = toggle)' in common,
 'visual e foco home': 'homeContentFocus.requestFocus()' in tv and 'height(168.dp)' in tv and 'TvHomeRow(' in tv,
 'categorias no player': all(x in picker for x in ('Key.DirectionLeft','Key.DirectionRight','Key.DirectionDown','up = headerFocus')),
 'seleção mantém resolução e player': 'BrProPanel.playbackUrl(active, target, prefs.liveFormat)' in player and 'play(resolved)' in player and 'onCatalogChanged = { catalogVersion++ }' in app,
 'demo local': 'BRPRO_LOCAL_DEMO' in app and 'android.resource://' in player and (root/'player/src/main/res/raw/nature_demo.mp4').is_file(),
 'proteção de acesso': 'filterNot(::isAdultContent)' in picker and 'filterNot { isAdultCategory(it.name) }' in picker,
 'motor de vídeo preservado': 'org.videolan.android:libvlc-all' in build and 'ExoPlayer.Builder' in player,
 'lista à esquerda e compacta': 'Alignment.CenterStart).fillMaxHeight()' in player and '.fillMaxWidth(.25f)' in player and 'RoundedCornerShape(topEnd = 18.dp, bottomEnd = 18.dp)' in picker,
 'inatividade reiniciada por controle e toque': all(x in player for x in ('LaunchedEffect(channelPickerOpen, channelPickerActivity)', 'delay(4_200L)', 'if (navigationKey) channelPickerActivity++', 'PointerEventPass.Initial', 'it.pressed || it.previousPressed')) and player.count('channelPickerActivity++') == 3,
 'auto-ocultação não cancela troca confirmada': 'delay(4_200L)\n        channelPickerOpen = false\n        controlsVisible = false' in player,
 'recursos XML válidos': all(ET.parse(f).getroot() is not None for f in root.rglob('*.xml')),
}
for name,ok in gates.items():
 print(('PASS' if ok else 'FAIL')+' '+name)
assert all(gates.values())
