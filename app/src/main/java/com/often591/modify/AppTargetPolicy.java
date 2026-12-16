package com.often591.modify;

/** Identity and reviewed state for one installed package; no package-name-only destructive writes. */
final class AppTargetPolicy {
    private AppTargetPolicy(){}
    static final class Target {
        final String pkg;
        final int uid;
        final long installedAt,updatedAt,version;
        final boolean installed,system,enabled;
        Target(String pkg,int uid,long installedAt,long updatedAt,long version,boolean installed,boolean system,boolean enabled){
            if(!AccessPolicy.validPackage(pkg)||uid<0||installedAt<0||updatedAt<0||version<0)
                throw new IllegalArgumentException("Invalid app identity");
            this.pkg=pkg;this.uid=uid;this.installedAt=installedAt;this.updatedAt=updatedAt;
            this.version=version;this.installed=installed;this.system=system;this.enabled=enabled;
        }
        boolean confirmedIdentity(){return installedAt>0||system&&!installed&&updatedAt>0;}
        boolean sameBuild(Target other){
            return other!=null&&confirmedIdentity()&&other.confirmedIdentity()&&pkg.equals(other.pkg)&&uid==other.uid
                    &&installedAt==other.installedAt&&updatedAt==other.updatedAt&&version==other.version&&system==other.system;
        }
        boolean sameReviewedState(Target other){return sameBuild(other)&&installed==other.installed&&enabled==other.enabled;}
    }
}
