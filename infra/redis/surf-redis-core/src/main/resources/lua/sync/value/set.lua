-- Keys
local dataKey    = KEYS[1]
local streamKey  = KEYS[2]
local versionKey = KEYS[3]

-- Args
local originId   = ARGV[1]
local delim      = ARGV[2]
local maxLen     = tonumber(ARGV[3])
local fieldType  = ARGV[4]
local fieldMsg   = ARGV[5]
local eventType  = ARGV[6]

local element    = ARGV[7]

local old        = redis.call('GET', dataKey)

redis.call('SET', dataKey, element, 'KEEPTTL')
local ver = redis.call('INCR', versionKey)

-- Payload: the new value, then the replaced value when the key was present
local payload = element
if old then
    payload = payload .. delim .. old
end
local msg = tostring(ver) .. delim .. originId .. delim .. payload
redis.call('XADD', streamKey, 'MAXLEN', '~', maxLen, '*', fieldType, eventType, fieldMsg, msg)

return ver
