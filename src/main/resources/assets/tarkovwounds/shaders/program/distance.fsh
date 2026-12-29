#version 150
uniform sampler2D DiffuseSampler;
uniform sampler2D WorldDepth;
uniform vec2 OutSize;
uniform float ProjectionA, ProjectionB, StartDistance, Scar, Pulse, Strength;
in vec2 uv;
out vec4 fragColor;
void main() {
    float depth = texture(WorldDepth,uv).r * 2.0 - 1.0;
    float distanceToCamera = abs(ProjectionB / min(-0.000001,depth+ProjectionA));
    float radius = max(Pulse, Scar * smoothstep(StartDistance, StartDistance*2.0,distanceToCamera)) * Strength;
    vec4 c = texture(DiffuseSampler,uv);
    if(radius>0.1) {
        vec2 d = vec2(radius) / OutSize;
        vec4 sum = 4.0*c;
        for(int i=-1;i<=1;i++) for(int j=-1;j<=1;j++)
            if(i!=0 || j!=0) sum += texture(DiffuseSampler,uv+d*vec2(i,j));
        c = mix(c,sum/12.0,min(1.0,radius));
    }
    fragColor=c;
}
