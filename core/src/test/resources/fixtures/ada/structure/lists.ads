generic
   type Element is private;
   with procedure Visit (E : Element);
package Lists is
   type List is tagged private;
   type Kind is (A, B);
   procedure Append (L : in out List; E : Element);
   function Length (L : List) return Natural;
   procedure Clear (L : in out List) is null;
   type Iface is interface;
   procedure Op (I : Iface) is abstract;
   type Ext is new List and Iface with private;
   protected Guard is
      entry Wait;
   end Guard;
   task Single;
private
   type List is tagged record
      Count : Natural := 0;
   end record;
   type Ext is new List and Iface with null record;
end Lists;
