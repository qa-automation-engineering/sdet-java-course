#!/usr/bin/env python3
"""Portable course commands; only downloads Maven from its official repository."""
import argparse, hashlib, os, pathlib, shutil, subprocess, sys, tarfile, urllib.request
ROOT=pathlib.Path(__file__).resolve().parents[1]
def maven():
    found=shutil.which('mvn.cmd' if os.name=='nt' else 'mvn')
    if found:return found
    version='3.9.9'; cache=ROOT/'.tools'; home=cache/f'apache-maven-{version}'
    exe=home/'bin'/('mvn.cmd' if os.name=='nt' else 'mvn')
    if not exe.exists():
        cache.mkdir(exist_ok=True)
        filename=f'apache-maven-{version}-bin.tar.gz'
        url=f'https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/{version}/{filename}'
        archive=cache/filename
        urllib.request.urlretrieve(url,archive)
        expected=urllib.request.urlopen(url+'.sha512',timeout=30).read().decode().split()[0]
        if hashlib.sha512(archive.read_bytes()).hexdigest()!=expected:raise RuntimeError('Maven checksum mismatch')
        with tarfile.open(archive) as tf:
            # Maven archive is authenticated by SHA512 from the official repository.
            for entry in tf.getmembers():
                dest=(cache/entry.name).resolve()
                if not dest.is_relative_to(cache.resolve()) or entry.issym() or entry.islnk():raise RuntimeError('Unsafe archive entry')
            tf.extractall(cache,filter='data')
    return str(exe)
def main():
    p=argparse.ArgumentParser();p.add_argument('action',choices=['doctor','core','full','package','serve','clean']);p.add_argument('--test');p.add_argument('--defect',choices=['none','wrong-total','duplicate-order','leaked-stock']);a=p.parse_args()
    if a.action=='doctor':
        for command in [['java','-version'],['python','--version'],['docker','info']]:
            try:subprocess.run(command,check=True)
            except (OSError,subprocess.CalledProcessError):print('Unavailable:',command[0])
        print('Core: JDK 21, Python 3.12+, network on first build. Full: Linux containers are also required.');return
    if a.action=='clean':
        shutil.rmtree(ROOT/'lab'/'target',ignore_errors=True);return
    if a.action=='serve':
        jar=ROOT/'lab'/'target'/'order-lab-1.0.0.jar'
        if not jar.exists():raise SystemExit('Run python tools/run.py package first')
        raise SystemExit(subprocess.call(['java','-jar',str(jar)]))
    command=[maven(),'-B','-ntp']
    command+=['package'] if a.action=='package' else ['test']
    if a.action=='full':command+=['-Pinfrastructure']
    if a.test:command+=['-Dtest='+a.test]
    if a.defect:command+=['-Dlab.defect='+a.defect]
    raise SystemExit(subprocess.call(command,cwd=ROOT/'lab'))
if __name__=='__main__':main()
