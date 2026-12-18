(function () {
    // shader precision promotion mediump -> highp. c3 effects qualify each variable (`mediump vec2 vTex`)
    // and are authored on desktop GPUs, which run mediump at fp32. mobile GPUs honor fp16: screen-space
    // coordinates of a full-resolution render target lose bits and an effect chain draws the scene in blocks.
    // every token, both stages: a uniform shared by vertex and fragment must keep one precision to link.
    // WebGL2 only: ES 3.0 mandates fragment highp.
    try {
        var gl2Proto = self.WebGL2RenderingContext && self.WebGL2RenderingContext.prototype;
        if (gl2Proto && gl2Proto.shaderSource) {
            var origShaderSource = gl2Proto.shaderSource;
            gl2Proto.shaderSource = function (shader, source) {
                return origShaderSource.call(this, shader, String(source).replace(/\bmediump\b/g, 'highp'));
            };
        }
    } catch (e) { /* leave shaders untouched if the hook fails */ }

})();
