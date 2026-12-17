#!/usr/bin/env python3
"""Verifica presenca de ABI 64-bit e alinhamento ELF em libs nativas de APK/AAB.
Nao substitui validacao final do Google Play Console em aparelhos de 16 KB.
"""
import io
import struct
import sys
import zipfile


def inspect_elf(blob, filename):
    if len(blob) < 64 or blob[:4] != b"\x7fELF":
        raise ValueError(f"{filename}: nao e ELF valido")
    bits = blob[4]
    endian = "<" if blob[5] == 1 else ">" if blob[5] == 2 else None
    if endian is None:
        raise ValueError(f"{filename}: ELF sem endian conhecido")
    if bits != 2:
        raise ValueError(f"{filename}: ABI de 64 bits esperada")
    phoff = struct.unpack_from(endian + "Q", blob, 32)[0]
    phentsize = struct.unpack_from(endian + "H", blob, 54)[0]
    phnum = struct.unpack_from(endian + "H", blob, 56)[0]
    if phnum == 0 or phentsize < 56:
        raise ValueError(f"{filename}: program headers inexistentes")
    alignments = []
    for idx in range(phnum):
        start = phoff + phentsize * idx
        if start + 56 > len(blob):
            raise ValueError(f"{filename}: program header truncado")
        p_type = struct.unpack_from(endian + "I", blob, start)[0]
        if p_type == 1:  # PT_LOAD
            p_align = struct.unpack_from(endian + "Q", blob, start+48)[0]
            alignments.append(p_align)
    if not alignments:
        raise ValueError(f"{filename}: nenhum PT_LOAD")
    return min(alignments)


def main(path):
    bad = []
    with zipfile.ZipFile(path) as z:
        candidates = [(n, z.getinfo(n)) for n in z.namelist()
                      if n.endswith('.so') and ('/lib/' in n or n.startswith('lib/'))]
        print(f"Bibliotecas nativas encontradas: {len(candidates)}")
        arch64 = [(n, info) for n,info in candidates if '/arm64-v8a/' in n or '/x86_64/' in n]
        arch32 = [(n,info) for n,info in candidates if '/armeabi-v7a/' in n or '/x86/' in n]
        if candidates and not arch64:
            bad.append('Somente ABI de 32 bits disponivel; falta arm64-v8a/x86_64')
        for name, info in arch64:
            try:
                align = inspect_elf(z.read(info), name)
                print(name, 'ELF PT_LOAD min align=', hex(align))
                if align < 16384:
                    bad.append(f'{name}: alinhamento ELF {hex(align)} inferior a 0x4000 (16 KB)')
            except Exception as exc:
                bad.append(str(exc))
    if bad:
        for problem in bad:
            print('FALHA:',problem,file=sys.stderr)
        print('Atualize/recompile bibliotecas nativas incompatíveis antes de publicar.',file=sys.stderr)
        sys.exit(1)
    print('ELF: nenhuma incompatibilidade evidente encontrada. Ainda valide no Play Console.')

if __name__ == '__main__':
    if len(sys.argv) != 2:
        print('Uso: check_native_libraries.py arquivo.aab|apk',file=sys.stderr)
        sys.exit(2)
    main(sys.argv[1])
