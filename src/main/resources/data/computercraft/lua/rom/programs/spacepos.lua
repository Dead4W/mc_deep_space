local x, y, z = deep_space.getPosition()
if x == nil then
    print("This computer is outside space.")
else
    print(("XYZ: %.3f / %.3f / %.3f"):format(x, y, z))
end
