#!/usr/bin/env python3
"""Reports compressed/uncompressed APK/AAB contents; no secrets or network."""
import collections
import pathlib
import sys
import zipfile

def classify(path):
    name = path.lower()
    if name.endswith('.so'):
        abi = next((x for x in ('arm64-v8a','armeabi-v7a','x86_64','x86') if x in name), 'other')
        return f'Bibliotecas nativas - {abi}'
    if name.endswith('.dex'): return 'Bytecode DEX'
    if '/res/' in name or name.startswith('res/'): return 'Recursos Android'
    if '/assets/' in name or name.startswith('assets/'): return 'Imagens e assets'
    return 'Outros arquivos'

lines=[]
for filename in sys.argv[1:]:
    path=pathlib.Path(filename)
    if not path.is_file(): continue
    lines.append(f'Arquivo: {path.name}; compactado: {path.stat().st_size/1048576:.1f} MiB')
    groups=collections.defaultdict(lambda: [0,0])
    with zipfile.ZipFile(path) as f:
        for z in f.infolist():
            if z.is_dir(): continue
            key=classify(z.filename)
            groups[key][0]+=z.file_size
            groups[key][1]+=z.compress_size
    for k,(raw,comp) in sorted(groups.items(),key=lambda item:-item[1][1]):
        lines.append(f'  {k}: armazenado {comp/1048576:.1f} MiB / descompactado {raw/1048576:.1f} MiB')
    lines.append('')
output='\n'.join(lines) or 'Nenhum pacote localizado.'
print(output)
pathlib.Path('RELATORIO_TAMANHO_BRPRO.txt').write_text(output+'\n',encoding='utf-8')
